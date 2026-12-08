mod schedule;
mod ui;

use chrono::{Datelike, Utc};
use chrono_tz::Asia::Baghdad;
use eframe::egui::{self, ViewportCommand};
use ksni::{blocking::TrayMethods, menu::StandardItem};
use schedule::{City, Schedule, Status};
use std::{
    collections::HashSet,
    fs,
    path::{Path, PathBuf},
    sync::{Arc, Mutex, mpsc},
    time::{Duration, SystemTime},
};
use zbus::{
    blocking::{Connection, connection::Builder},
    fdo::RequestNameFlags,
};

const APP_ID: &str = "io.github.katibang.KatiBang";
const OBJECT: &str = "/io/github/katibang/KatiBang";
const ICON: &[u8] = include_bytes!("../assets/kati-bang.png");

enum Event {
    Open,
    Refresh,
    Quit,
    Detected(Option<String>),
    Updated(String, Result<City, String>),
}

#[derive(Clone)]
struct Events {
    sender: mpsc::Sender<Event>,
    wake: mpsc::SyncSender<()>,
}

impl Events {
    fn send(&self, event: Event) {
        if self.sender.send(event).is_ok() {
            let _ = self.wake.try_send(());
        }
    }
}

struct Service {
    events: Events,
    status: Arc<Mutex<Status>>,
}

#[zbus::interface(name = "io.github.katibang.KatiBang")]
impl Service {
    fn open(&self) {
        self.events.send(Event::Open);
    }

    fn quit(&self) {
        self.events.send(Event::Quit);
    }

    fn get_status(&self) -> String {
        serde_json::to_string(&*self.status.lock().unwrap()).unwrap_or_default()
    }
}

struct Tray {
    events: Events,
    label: String,
}

impl ksni::Tray for Tray {
    fn id(&self) -> String {
        APP_ID.into()
    }

    fn title(&self) -> String {
        "Kati Bang".into()
    }

    fn icon_name(&self) -> String {
        APP_ID.into()
    }

    fn icon_pixmap(&self) -> Vec<ksni::Icon> {
        let rgba = image::load_from_memory(ICON)
            .expect("embedded icon")
            .thumbnail(32, 32)
            .into_rgba8();
        let (width, height) = rgba.dimensions();
        let mut argb = rgba.into_raw();
        for pixel in argb.chunks_exact_mut(4) {
            pixel.rotate_right(1);
        }
        vec![ksni::Icon {
            width: width as i32,
            height: height as i32,
            data: argb,
        }]
    }

    fn tool_tip(&self) -> ksni::ToolTip {
        ksni::ToolTip {
            title: "Kati Bang".into(),
            description: self.label.clone(),
            ..Default::default()
        }
    }

    fn activate(&mut self, _x: i32, _y: i32) {
        self.events.send(Event::Open);
    }

    fn menu(&self) -> Vec<ksni::MenuItem<Self>> {
        vec![
            StandardItem {
                label: self.label.clone(),
                enabled: false,
                ..Default::default()
            }
            .into(),
            StandardItem {
                label: "Open Kati Bang".into(),
                activate: Box::new(|tray: &mut Tray| tray.events.send(Event::Open)),
                ..Default::default()
            }
            .into(),
            StandardItem {
                label: "Refresh timetable".into(),
                activate: Box::new(|tray: &mut Tray| tray.events.send(Event::Refresh)),
                ..Default::default()
            }
            .into(),
            StandardItem {
                label: "Quit".into(),
                activate: Box::new(|tray: &mut Tray| tray.events.send(Event::Quit)),
                ..Default::default()
            }
            .into(),
        ]
    }
}

struct App {
    schedule: Schedule,
    selected: usize,
    year: i32,
    month: u32,
    query: String,
    message: String,
    dirs: Dirs,
    events: Events,
    receiver: mpsc::Receiver<Event>,
    shared_status: Arc<Mutex<Status>>,
    next: Status,
    tray_updates: mpsc::Sender<String>,
    tray_label: String,
    refreshing: HashSet<String>,
    should_detect: bool,
    detecting: bool,
    page: ui::Page,
    logo: egui::TextureHandle,
    last_day: chrono::NaiveDate,
    scrolled_view: Option<(usize, i32, u32)>,
    twelve_hour: bool,
}

struct Dirs {
    config: PathBuf,
    cache: PathBuf,
}

impl Dirs {
    fn new() -> Self {
        let home = std::env::var_os("HOME")
            .map(PathBuf::from)
            .unwrap_or_default();
        let config = std::env::var_os("XDG_CONFIG_HOME")
            .map(PathBuf::from)
            .unwrap_or_else(|| home.join(".config"));
        let cache = std::env::var_os("XDG_CACHE_HOME")
            .map(PathBuf::from)
            .unwrap_or_else(|| home.join(".cache"));
        Self {
            config: config.join("kati-bang"),
            cache: cache.join("kati-bang"),
        }
    }

    fn format_file(&self) -> PathBuf {
        self.config.join("time-format")
    }

    fn city_file(&self) -> PathBuf {
        self.config.join("city")
    }

    fn cache_file(&self, city: &City) -> PathBuf {
        self.cache.join(format!("{}.json", city.id))
    }

    fn remember_city(&self, id: &str) -> std::io::Result<()> {
        fs::create_dir_all(&self.config)?;
        let temporary = self.config.join("city.tmp");
        fs::write(&temporary, id)?;
        fs::rename(temporary, self.city_file())
    }

    fn autostart(&self) -> PathBuf {
        self.config
            .parent()
            .unwrap_or(Path::new("."))
            .join("autostart")
            .join(format!("{APP_ID}.desktop"))
    }

    fn set_autostart(&self, enabled: bool) -> std::io::Result<()> {
        let path = self.autostart();
        if enabled {
            let executable = std::env::current_exe()?;
            let executable = executable
                .to_string_lossy()
                .replace("\\", "\\\\")
                .replace('"', "\\\"")
                .replace('$', "\\$")
                .replace('`', "\\`")
                .replace('%', "%%");
            fs::create_dir_all(path.parent().expect("autostart directory"))?;
            fs::write(
                path,
                format!(
                    "[Desktop Entry]\nType=Application\nName=Kati Bang\nExec=\"{executable}\" --background\nIcon={APP_ID}\n"
                ),
            )
        } else {
            match fs::remove_file(path) {
                Err(error) if error.kind() == std::io::ErrorKind::NotFound => Ok(()),
                result => result,
            }
        }
    }
}

impl App {
    fn city(&self) -> &City {
        &self.schedule.cities[self.selected]
    }

    fn choose_city(&mut self, index: usize) {
        self.should_detect = false;
        self.selected = index;
        self.message.clear();
        let id = self.city().id.clone();
        if let Err(error) = self.dirs.remember_city(&id) {
            self.message = format!("Could not save city · {error}");
        }
        self.refresh_if_needed();
    }

    fn set_twelve_hour(&mut self, twelve: bool) {
        self.twelve_hour = twelve;
        let result = fs::create_dir_all(&self.dirs.config)
            .and_then(|()| fs::write(self.dirs.format_file(), if twelve { "12" } else { "24" }));
        if let Err(error) = result {
            self.message = format!("Could not save time format · {error}");
        }
    }

    fn refresh_if_needed(&mut self) {
        let city = self.city();
        let today = Utc::now().with_timezone(&Baghdad).date_naive();
        let recent = fs::metadata(self.dirs.cache_file(city))
            .and_then(|file| file.modified())
            .ok()
            .and_then(|modified| SystemTime::now().duration_since(modified).ok())
            .is_some_and(|age| age < Duration::from_secs(24 * 60 * 60));
        if !recent || city.day(today).is_none() {
            self.refresh();
        }
    }

    fn refresh(&mut self) {
        let city = self.city();
        let id = city.id.clone();
        let cache = self.dirs.cache_file(city);
        if !self.refreshing.insert(id.clone()) {
            return;
        }
        let today = Utc::now().with_timezone(&Baghdad).date_naive();
        let events = self.events.clone();
        std::thread::spawn(move || {
            let result = schedule::refresh(&id, today, &cache);
            events.send(Event::Updated(id, result));
        });
    }

    fn use_location(&mut self) {
        match fs::remove_file(self.dirs.city_file()) {
            Ok(()) => {}
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => {}
            Err(error) => {
                self.message = format!("Could not switch to automatic location · {error}");
                return;
            }
        }
        self.detect();
    }

    fn detect(&mut self) {
        if self.detecting {
            return;
        }
        self.should_detect = true;
        self.detecting = true;
        let events = self.events.clone();
        std::thread::spawn(move || events.send(Event::Detected(schedule::detect_city())));
    }
}

impl eframe::App for App {
    fn logic(&mut self, ctx: &egui::Context, _frame: &mut eframe::Frame) {
        while let Ok(event) = self.receiver.try_recv() {
            match event {
                Event::Open => {
                    ctx.send_viewport_cmd(ViewportCommand::Visible(true));
                    ctx.send_viewport_cmd(ViewportCommand::Focus);
                }
                Event::Refresh => self.refresh(),
                Event::Quit => {
                    ctx.send_viewport_cmd(ViewportCommand::Close);
                }
                Event::Detected(detected) => {
                    self.detecting = false;
                    if self.should_detect {
                        self.should_detect = false;
                        let city = detected.and_then(|id| {
                            self.schedule.cities.iter().position(|city| {
                                city.id.eq_ignore_ascii_case(&id) || city.name_ckb == id
                            })
                        });
                        if let Some(index) = city {
                            self.selected = index;
                            self.message.clear();
                            self.refresh_if_needed();
                        } else {
                            self.selected = fallback_city(&self.schedule);
                            self.message =
                                format!("Location unavailable. Showing {}.", self.city().id);
                            self.refresh_if_needed();
                        }
                    }
                }
                Event::Updated(id, result) => {
                    self.refreshing.remove(&id);
                    if let Some(city) = self.schedule.cities.iter_mut().find(|city| city.id == id) {
                        match result {
                            Ok(update) => city.merge(update),
                            Err(error) => {
                                eprintln!("Could not refresh {id}: {error}");
                                if self.city().id == id {
                                    self.message =
                                        "Refresh unavailable. Showing saved times.".into();
                                }
                            }
                        }
                    }
                }
            }
        }
        let now = Utc::now();
        let today = now.with_timezone(&Baghdad).date_naive();
        if today != self.last_day {
            if (self.year, self.month) == (self.last_day.year(), self.last_day.month()) {
                (self.year, self.month) = (today.year(), today.month());
            }
            self.last_day = today;
            self.refresh_if_needed();
        }
        self.next = self.city().next(now);
        *self.shared_status.lock().unwrap() = self.next.clone();
        let label = self.next.label(now);
        if label != self.tray_label {
            let _ = self.tray_updates.send(label.clone());
            self.tray_label = label;
        }
        #[cfg(debug_assertions)]
        self.snapshot(ctx);
        ctx.request_repaint_after(Duration::from_secs(1));
    }

    fn ui(&mut self, ui: &mut egui::Ui, _frame: &mut eframe::Frame) {
        self.draw(ui);
    }
}

#[cfg(debug_assertions)]
impl App {
    /// Development aid: `KATI_BANG_SNAPSHOT=dir` saves a PNG of every page, then quits.
    fn snapshot(&mut self, ctx: &egui::Context) {
        let Some(dir) = std::env::var_os("KATI_BANG_SNAPSHOT").map(PathBuf::from) else {
            return;
        };
        let frame = ctx.cumulative_frame_nr();
        let pages = [
            ui::Page::Today,
            ui::Page::Month,
            ui::Page::Cities,
            ui::Page::Settings,
        ];
        let step = (frame / 20) as usize;
        if step >= pages.len() {
            if frame % 20 == 10 {
                ctx.send_viewport_cmd(ViewportCommand::Close);
            }
        } else {
            self.page = pages[step];
            if frame % 20 == 15 {
                let path = dir.join(format!("page-{step}.png"));
                ctx.request_screenshot(move |image| {
                    let [w, h] = image.resolution();
                    let bytes: Vec<u8> = image.pixels().iter().flat_map(|c| c.to_array()).collect();
                    let _ = image::save_buffer(
                        &path,
                        &bytes,
                        w as u32,
                        h as u32,
                        image::ColorType::Rgba8,
                    );
                });
            }
        }
        ctx.request_repaint();
    }
}

fn dirs_format_file() -> PathBuf {
    Dirs::new().format_file()
}

fn fallback_city(schedule: &Schedule) -> usize {
    ["Akre", "Duhok"]
        .into_iter()
        .find_map(|id| schedule.cities.iter().position(|city| city.id == id))
        .unwrap_or(0)
}

fn initial_size() -> [f32; 2] {
    #[cfg(debug_assertions)]
    if let Some((w, h)) = std::env::var("KATI_BANG_SIZE")
        .ok()
        .and_then(|size| size.split_once('x').map(|(w, h)| (w.parse(), h.parse())))
        && let (Ok(w), Ok(h)) = (w, h)
    {
        return [w, h];
    }
    [1040.0, 740.0]
}

fn open_existing(connection: &Connection) -> zbus::Result<()> {
    zbus::blocking::Proxy::new(connection, APP_ID, OBJECT, APP_ID)?.call("Open", &())
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let background = std::env::args().any(|arg| arg == "--background");
    let connection = Connection::session()?;
    let (sender, receiver) = mpsc::channel();
    let (wake, wake_receiver) = mpsc::sync_channel(1);
    let events = Events { sender, wake };
    let shared_status = Arc::new(Mutex::new(Status::default()));
    let service = Service {
        events: events.clone(),
        status: shared_status.clone(),
    };
    let dbus = Builder::session()?.serve_at(OBJECT, service)?.build()?;
    match dbus.request_name_with_flags(APP_ID, RequestNameFlags::DoNotQueue.into()) {
        Ok(_) => {}
        Err(zbus::Error::NameTaken) => {
            if !background {
                open_existing(&connection)?;
            }
            return Ok(());
        }
        Err(error) => return Err(error.into()),
    }
    let dirs = Dirs::new();
    let mut schedule = Schedule::bundled()?;
    for city in &mut schedule.cities {
        if let Some(cached) = schedule::load_city(&dirs.cache_file(city))
            && cached.id == city.id
        {
            city.merge(cached);
        }
    }
    let saved = fs::read_to_string(dirs.city_file()).ok().and_then(|saved| {
        schedule
            .cities
            .iter()
            .position(|city| city.id == saved.trim())
    });
    let selected = saved.unwrap_or_else(|| fallback_city(&schedule));
    let today = Utc::now().with_timezone(&Baghdad).date_naive();
    let app_icon = image::load_from_memory(ICON)?.into_rgba8();
    let (width, height) = app_icon.dimensions();
    let options = eframe::NativeOptions {
        renderer: eframe::Renderer::Wgpu,
        viewport: egui::ViewportBuilder::default()
            .with_app_id(APP_ID)
            .with_visible(!background)
            .with_decorations(false)
            .with_clamp_size_to_monitor_size(true)
            .with_icon(egui::IconData {
                rgba: app_icon.into_raw(),
                width,
                height,
            })
            .with_inner_size(initial_size())
            .with_min_inner_size([560.0, 400.0]),
        ..Default::default()
    };
    eframe::run_native(
        "Kati Bang",
        options,
        Box::new(move |creation| {
            let ctx = creation.egui_ctx.clone();
            ui::configure(&ctx);
            // Keep tray and D-Bus callbacks independent of the Wayland event loop.
            std::thread::spawn(move || {
                while wake_receiver.recv().is_ok() {
                    ctx.request_repaint();
                }
            });
            let (tray_updates, tray_receiver) = mpsc::channel();
            let tray_events = events.clone();
            std::thread::spawn(move || {
                let Ok(tray) = (Tray {
                    events: tray_events,
                    label: "Kati Bang".into(),
                })
                .spawn() else {
                    return;
                };
                while let Ok(label) = tray_receiver.recv() {
                    let label = tray_receiver.try_iter().last().unwrap_or(label);
                    if tray.update(|tray| tray.label = label).is_none() {
                        break;
                    }
                }
            });
            let mut app = App {
                schedule,
                selected,
                year: today.year(),
                month: today.month(),
                query: String::new(),
                message: String::new(),
                dirs,
                events,
                receiver,
                shared_status,
                next: Status::default(),
                tray_updates,
                tray_label: String::new(),
                refreshing: HashSet::new(),
                should_detect: false,
                detecting: false,
                page: ui::Page::Today,
                logo: creation.egui_ctx.load_texture(
                    "app-icon",
                    egui::ColorImage::from_rgba_unmultiplied(
                        [width as usize, height as usize],
                        &image::load_from_memory(ICON)
                            .expect("embedded icon")
                            .into_rgba8(),
                    ),
                    egui::TextureOptions::LINEAR,
                ),
                last_day: today,
                scrolled_view: None,
                twelve_hour: fs::read_to_string(dirs_format_file()).is_ok_and(|v| v.trim() == "12"),
            };
            if saved.is_none() {
                app.detect();
            }
            app.refresh_if_needed();
            Ok(Box::new(app))
        }),
    )?;
    Ok(())
}
