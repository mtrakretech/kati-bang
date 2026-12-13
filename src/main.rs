mod calc;
mod schedule;
mod screens;
mod settings;
mod sound;
mod ticker;
mod ui;

use chrono::{Datelike, Utc};
use eframe::egui::{self, ViewportCommand};
use ksni::{blocking::TrayMethods, menu::StandardItem};
use schedule::{City, Schedule, Status};
use settings::Settings;
use std::{
    collections::HashSet,
    fs,
    path::{Path, PathBuf},
    sync::{Arc, Mutex, mpsc},
    time::{Duration, SystemTime},
};
use ticker::Shared;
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
        mark_quit();
        self.events.send(Event::Quit);
        // A hidden window may not be drawing frames; make sure the process ends.
        std::thread::spawn(|| {
            std::thread::sleep(Duration::from_millis(800));
            std::process::exit(0);
        });
    }

    /// End the process immediately, even if the window or a refresh is stuck.
    fn force_stop(&self) {
        force_stop();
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
            StandardItem {
                label: "Force stop".into(),
                activate: Box::new(|_: &mut Tray| force_stop()),
                ..Default::default()
            }
            .into(),
        ]
    }
}

/// Keeps the tray icon in step with the setting and the countdown.
fn spawn_tray(events: Events, shared: Arc<Mutex<Shared>>) -> mpsc::Sender<String> {
    let (updates, receiver) = mpsc::channel::<String>();
    std::thread::spawn(move || {
        let mut tray = None;
        let mut label = String::from("Kati Bang");
        let mut retry = std::time::Instant::now();
        loop {
            let show = shared.lock().unwrap().settings.show_tray;
            if show && tray.is_none() && std::time::Instant::now() >= retry {
                retry = std::time::Instant::now() + Duration::from_secs(10);
                // At login the tray host can start after us; register when it does.
                tray = Tray {
                    events: events.clone(),
                    label: label.clone(),
                }
                .assume_sni_available(true)
                .spawn()
                .inspect_err(|error| eprintln!("Could not show the tray icon: {error}"))
                .ok();
            } else if !show && let Some(handle) = tray.take() {
                handle.shutdown().wait();
                retry = std::time::Instant::now();
            }
            match receiver.recv_timeout(Duration::from_secs(1)) {
                Ok(next) => {
                    label = receiver.try_iter().last().unwrap_or(next);
                    if let Some(handle) = &tray
                        && handle.update(|tray| tray.label = label.clone()).is_none()
                    {
                        tray = None;
                    }
                }
                Err(mpsc::RecvTimeoutError::Timeout) => {}
                Err(mpsc::RecvTimeoutError::Disconnected) => break,
            }
        }
    });
    updates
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
    settings: Settings,
    shared: Arc<Mutex<Shared>>,
    quitting: bool,
    zoom: f32,
    country: String,
    screens: Vec<screens::Screen>,
    /// Monitor being edited on the Taskbar tab; `None` edits the shared settings.
    screen: Option<String>,
    settings_tab: ui::SettingsTab,
    dbus: Connection,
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

    fn settings_file(&self) -> PathBuf {
        self.config.join("settings.json")
    }

    fn quit_flag(&self) -> PathBuf {
        self.cache.join("quit")
    }

    fn city_file(&self) -> PathBuf {
        self.config.join("city")
    }

    /// The last automatically detected city, used until detection answers again.
    fn detected_file(&self) -> PathBuf {
        self.config.join("detected")
    }

    fn read_city(&self, path: PathBuf, schedule: &Schedule) -> Option<usize> {
        schedule.find(fs::read_to_string(path).ok()?.trim())
    }

    fn remember_detected(&self, id: &str) {
        let _ = fs::create_dir_all(&self.config);
        let _ = fs::write(self.detected_file(), id);
    }

    /// True when the published timetable should be downloaded again.
    fn stale(&self, city: &City) -> bool {
        if city.calculated() {
            return false;
        }
        let today = Utc::now().with_timezone(&city.tz()).date_naive();
        let recent = fs::metadata(self.cache_file(city))
            .and_then(|file| file.modified())
            .ok()
            .and_then(|modified| SystemTime::now().duration_since(modified).ok())
            .is_some_and(|age| age < Duration::from_secs(24 * 60 * 60));
        !recent || city.day(today).is_none()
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

    pub fn save_settings(&mut self) {
        self.shared.lock().unwrap().settings = self.settings.clone();
        if let Err(error) = self.settings.save(&self.dirs.settings_file()) {
            self.message = format!("Could not save settings · {error}");
        }
    }

    fn continue_in_background(&mut self) {
        let _ = self.dbus.release_name(APP_ID);
        if let Ok(executable) = std::env::current_exe() {
            let _ = std::process::Command::new(executable)
                .arg("--background")
                .env_remove("KATI_BANG_TEST_CLOSE")
                .env_remove("KATI_BANG_SNAPSHOT")
                .stdin(std::process::Stdio::null())
                .stdout(std::process::Stdio::null())
                .stderr(std::process::Stdio::null())
                .spawn();
        }
        std::process::exit(0);
    }

    pub fn quit(&mut self, ctx: &egui::Context) {
        mark_quit();
        self.quitting = true;
        ctx.send_viewport_cmd(ViewportCommand::Close);
    }

    fn sync_shared(&self) {
        let city = self.city();
        let mut shared = self.shared.lock().unwrap();
        shared.city = city.name_ckb.clone();
        shared.city_id = city.id.clone();
        shared.tz = city.tz();
        shared.upcoming = ticker::upcoming(city, Utc::now());
    }

    fn refresh_if_needed(&mut self) {
        let today = Utc::now().with_timezone(&self.city().tz()).date_naive();
        let selected = self.selected;
        self.schedule.cities[selected].ensure_ahead(today);
        if self.dirs.stale(self.city()) {
            self.refresh();
        }
    }

    fn refresh(&mut self) {
        let city = self.city();
        if city.calculated() {
            return;
        }
        let id = city.id.clone();
        let cache = self.dirs.cache_file(city);
        let today = Utc::now().with_timezone(&city.tz()).date_naive();
        if !self.refreshing.insert(id.clone()) {
            return;
        }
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
                Event::Quit => self.quit(ctx),
                Event::Detected(detected) => {
                    self.detecting = false;
                    if self.should_detect {
                        self.should_detect = false;
                        let city = detected.and_then(|id| self.schedule.find(&id));
                        if let Some(index) = city {
                            self.selected = index;
                            self.message.clear();
                            self.dirs.remember_detected(&self.city().id);
                            self.country = self.city().country.clone();
                            self.refresh_if_needed();
                        } else {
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
        #[cfg(debug_assertions)]
        if ctx.input(|input| input.viewport().close_requested()) {
            eprintln!("close requested (quitting={})", self.quitting);
        }
        if ctx.input(|input| input.viewport().close_requested())
            && self.settings.close_to_background
            && !self.quitting
        {
            // Wayland does not let an app hide its own window, so hand over to a fresh
            // hidden instance (which keeps the panel, tray and notifications) and exit.
            ctx.send_viewport_cmd(ViewportCommand::CancelClose);
            self.continue_in_background();
        }
        let zoom = self.settings.zoom.unwrap_or(self.zoom);
        if (ctx.zoom_factor() - zoom).abs() > 0.001 {
            ctx.set_zoom_factor(zoom);
        }
        let now = Utc::now();
        let today = now.with_timezone(&self.city().tz()).date_naive();
        if today != self.last_day {
            if (self.year, self.month) == (self.last_day.year(), self.last_day.month()) {
                (self.year, self.month) = (today.year(), today.month());
            }
            self.last_day = today;
            self.refresh_if_needed();
        }
        self.next = self.city().next(now);
        self.sync_shared();
        let label = ticker::status(&self.shared.lock().unwrap(), now.timestamp()).detail;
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
        // `KATI_BANG_TEST_CLOSE=1`: press the window's Close after a moment.
        if std::env::var_os("KATI_BANG_TEST_CLOSE").is_some() {
            static START: std::sync::OnceLock<std::time::Instant> = std::sync::OnceLock::new();
            static SENT: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);
            let start = START.get_or_init(std::time::Instant::now);
            if start.elapsed().as_secs() >= 6
                && !SENT.swap(true, std::sync::atomic::Ordering::SeqCst)
            {
                eprintln!("test: sending Close");
                ctx.send_viewport_cmd(ViewportCommand::Close);
            }
            ctx.request_repaint();
        }
        let Some(dir) = std::env::var_os("KATI_BANG_SNAPSHOT").map(PathBuf::from) else {
            return;
        };
        let frame = ctx.cumulative_frame_nr();
        use ui::{Page, SettingsTab as Tab};
        let pages = [
            (Page::Today, Tab::Taskbar),
            (Page::Month, Tab::Taskbar),
            (Page::Cities, Tab::Taskbar),
            (Page::Settings, Tab::Taskbar),
            (Page::Settings, Tab::Notifications),
            (Page::Settings, Tab::Visibility),
            (Page::Settings, Tab::Appearance),
            (Page::Settings, Tab::Window),
            (Page::Settings, Tab::Data),
        ];
        let step = (frame / 20) as usize;
        if step >= pages.len() {
            if frame % 20 == 10 {
                self.quitting = true;
                ctx.send_viewport_cmd(ViewportCommand::Close);
            }
        } else {
            (self.page, self.settings_tab) = pages[step];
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

/// Stop right now: mark it as a deliberate quit (so the panel does not restart it)
/// and end the process without waiting for the window or background threads.
pub fn force_stop() -> ! {
    mark_quit();
    std::process::exit(0)
}

/// Panel countdown, tray and notifications with no window. Opening hands over to a
/// normal instance with a window, which keeps the countdown going itself.
fn run_headless(
    dbus: Connection,
    events: Events,
    receiver: mpsc::Receiver<Event>,
    shared: Arc<Mutex<Shared>>,
    status: Arc<Mutex<Status>>,
    mut schedule: Schedule,
    mut selected: usize,
) -> ! {
    let tray_updates = spawn_tray(events.clone(), shared.clone());
    let dirs = Dirs::new();
    let automatic = dirs.read_city(dirs.city_file(), &schedule).is_none();
    let detector = events.clone();
    let refresher = events.clone();
    let mut next_detection = std::time::Instant::now();
    let mut next_refresh = std::time::Instant::now();
    let mut label = String::new();
    let mut last_day = None;
    loop {
        match receiver.recv_timeout(Duration::from_secs(2)) {
            Ok(Event::Open) => {
                // Let the tray click or D-Bus call that asked for this get its reply.
                std::thread::sleep(Duration::from_millis(200));
                let _ = dbus.release_name(APP_ID);
                if let Ok(executable) = std::env::current_exe() {
                    let _ = std::process::Command::new(executable)
                        .stdin(std::process::Stdio::null())
                        .stdout(std::process::Stdio::null())
                        .stderr(std::process::Stdio::null())
                        .spawn();
                }
                std::process::exit(0);
            }
            Ok(Event::Quit) => {
                mark_quit();
                std::process::exit(0);
            }
            Ok(Event::Refresh) => next_refresh = std::time::Instant::now(),
            Ok(Event::Detected(found)) => {
                if let Some(index) = found.and_then(|id| schedule.find(&id)) {
                    // Check again hourly in case the computer moved.
                    next_detection = std::time::Instant::now() + Duration::from_secs(3600);
                    dirs.remember_detected(&schedule.cities[index].id);
                    if index != selected {
                        selected = index;
                        last_day = None;
                        next_refresh = std::time::Instant::now();
                    }
                }
            }
            Ok(Event::Updated(id, result)) => match result {
                Ok(update) => {
                    if let Some(city) = schedule.cities.iter_mut().find(|city| city.id == id) {
                        city.merge(update);
                        last_day = None;
                    }
                }
                Err(error) => eprintln!("Could not refresh {id}: {error}"),
            },
            Err(mpsc::RecvTimeoutError::Timeout) => {}
            Err(mpsc::RecvTimeoutError::Disconnected) => std::process::exit(0),
        }
        // Retried every minute until the network answers.
        if automatic && std::time::Instant::now() >= next_detection {
            next_detection = std::time::Instant::now() + Duration::from_secs(60);
            let events = detector.clone();
            std::thread::spawn(move || events.send(Event::Detected(schedule::detect_city())));
        }
        if std::time::Instant::now() >= next_refresh {
            next_refresh = std::time::Instant::now() + Duration::from_secs(3600);
            let city = &schedule.cities[selected];
            if dirs.stale(city) {
                let id = city.id.clone();
                let cache = dirs.cache_file(city);
                let today = Utc::now().with_timezone(&city.tz()).date_naive();
                let events = refresher.clone();
                std::thread::spawn(move || {
                    let result = schedule::refresh(&id, today, &cache);
                    events.send(Event::Updated(id, result));
                });
            }
        }
        // Keep a week of times ahead, rebuilt when the day, city or data changes.
        let now = Utc::now();
        let city = &mut schedule.cities[selected];
        let today = now.with_timezone(&city.tz()).date_naive();
        if last_day != Some(today) {
            last_day = Some(today);
            city.ensure_ahead(today);
            let mut shared = shared.lock().unwrap();
            shared.city = city.name_ckb.clone();
            shared.city_id = city.id.clone();
            shared.tz = city.tz();
            shared.upcoming = ticker::upcoming(city, now);
        }
        let detail = status.lock().unwrap().detail.clone();
        if detail != label {
            label = detail;
            let _ = tray_updates.send(label.clone());
        }
    }
}

fn mark_quit() {
    let flag = Dirs::new().quit_flag();
    if let Some(parent) = flag.parent() {
        let _ = fs::create_dir_all(parent);
    }
    let _ = fs::write(flag, "");
}

fn fallback_city(schedule: &Schedule) -> usize {
    schedule.find("Erbil").unwrap_or(0)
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
    let _ = fs::remove_file(dirs.quit_flag());
    let settings = Settings::load(&dirs.settings_file());
    let mut schedule = Schedule::bundled()?;
    for city in &mut schedule.cities {
        if let Some(cached) = schedule::load_city(&dirs.cache_file(city))
            && cached.id == city.id
        {
            city.merge(cached);
        }
    }
    let saved = dirs.read_city(dirs.city_file(), &schedule);
    let selected = saved
        .or_else(|| dirs.read_city(dirs.detected_file(), &schedule))
        .unwrap_or_else(|| fallback_city(&schedule));
    let today = Utc::now()
        .with_timezone(&schedule.cities[selected].tz())
        .date_naive();
    schedule.cities[selected].ensure_ahead(today);
    let shared = Arc::new(Mutex::new(Shared {
        settings: settings.clone(),
        city: schedule.cities[selected].name_ckb.clone(),
        city_id: schedule.cities[selected].id.clone(),
        tz: schedule.cities[selected].tz(),
        upcoming: ticker::upcoming(&schedule.cities[selected], Utc::now()),
    }));
    ticker::spawn(shared.clone(), shared_status.clone());
    if background {
        // No window: Wayland cannot hide one, so the background instance has none.
        run_headless(
            dbus,
            events,
            receiver,
            shared,
            shared_status,
            schedule,
            selected,
        );
    }
    let app_icon = image::load_from_memory(ICON)?.into_rgba8();
    let (width, height) = app_icon.dimensions();
    let options = eframe::NativeOptions {
        renderer: eframe::Renderer::Wgpu,
        multisampling: 4,
        viewport: egui::ViewportBuilder::default()
            .with_app_id(APP_ID)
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
            let tray_updates = spawn_tray(events.clone(), shared.clone());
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
                screens: screens::list(),
                screen: None,
                settings,
                shared,
                quitting: false,
                country: String::new(),
                settings_tab: ui::SettingsTab::Taskbar,
                dbus,
                zoom: settings::system_text_scale(),
            };
            app.country = app.city().country.clone();
            if saved.is_none() {
                app.detect();
            }
            app.refresh_if_needed();
            Ok(Box::new(app))
        }),
    )?;
    Ok(())
}
