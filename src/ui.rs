use crate::settings::{Panel, Remaining, ScreenPanel, Tone};
use crate::{
    App,
    schedule::{Day, PRAYERS},
};
use chrono::{DateTime, Datelike, NaiveDate, TimeZone, Utc};
use chrono_tz::{Asia::Baghdad, Tz};
use eframe::egui::{
    self, Align, Align2, Button, Color32, FontData, FontFamily, FontId, Frame, Layout, Margin,
    Painter, Rect, RichText, ScrollArea, Sense, Stroke, Ui, Vec2, pos2, vec2,
};

const BACKGROUND: Color32 = Color32::from_rgb(11, 15, 22);
const SIDEBAR: Color32 = Color32::from_rgb(17, 22, 31);
const SURFACE: Color32 = Color32::from_rgb(23, 29, 41);
const RAISED: Color32 = Color32::from_rgb(33, 41, 56);
const INK: Color32 = Color32::from_rgb(239, 240, 246);
const MUTED: Color32 = Color32::from_rgb(161, 172, 193);
const FAINT: Color32 = Color32::from_rgb(124, 136, 158);
const EDGE: Color32 = Color32::from_rgb(44, 53, 71);
const SELECTED: Color32 = Color32::from_rgb(58, 40, 36);
const ACCENT: Color32 = Color32::from_rgb(255, 164, 113);
const GOOD: Color32 = Color32::from_rgb(126, 211, 160);
const ROW: f32 = 30.0;
/// Zain's Arabic letters are drawn smaller than Plex's Latin at the same size.
const ZAIN_SCALE: f32 = 1.12;

#[derive(Clone, Copy, PartialEq)]
pub enum Page {
    Today,
    Month,
    Cities,
    Settings,
}

const NAV: [(Page, &str); 4] = [
    (Page::Today, "Today"),
    (Page::Month, "Monthly timetable"),
    (Page::Cities, "Cities"),
    (Page::Settings, "Settings"),
];

pub fn configure(ctx: &egui::Context) {
    let mut fonts = egui::FontDefinitions::default();
    // Latin text in IBM Plex; Kurdish and Arabic in Zain (Google Fonts). The Plex files
    // are Latin-only subsets without the space, so Arabic-script text and the spaces
    // between its words all come from Zain and keep their right-to-left word order.
    let zain = egui::FontTweak {
        scale: ZAIN_SCALE,
        ..Default::default()
    };
    for (name, bytes, tweak) in [
        (
            "Plex Medium",
            include_bytes!("../assets/IBMPlexSansLatin-Medium.ttf").as_slice(),
            None,
        ),
        (
            "Plex Bold",
            include_bytes!("../assets/IBMPlexSansLatin-Bold.ttf").as_slice(),
            None,
        ),
        (
            "Zain Regular",
            include_bytes!("../assets/Zain-Regular.ttf").as_slice(),
            Some(zain.clone()),
        ),
        (
            "Zain Bold",
            include_bytes!("../assets/Zain-Bold.ttf").as_slice(),
            Some(zain),
        ),
    ] {
        let data = FontData::from_static(bytes);
        let data = match tweak {
            Some(tweak) => data.tweak(tweak),
            None => data,
        };
        fonts.font_data.insert(name.into(), data.into());
    }
    let defaults = fonts
        .families
        .get(&FontFamily::Proportional)
        .cloned()
        .unwrap_or_default();
    let mut regular = vec!["Plex Medium".to_string(), "Zain Regular".to_string()];
    regular.extend(defaults.iter().cloned());
    let mut heavy = vec!["Plex Bold".to_string(), "Zain Bold".to_string()];
    heavy.extend(defaults.iter().cloned());
    fonts.families.insert(FontFamily::Proportional, regular);
    fonts.families.insert(bold_family(), heavy);
    ctx.set_fonts(fonts);
    ctx.global_style_mut(|style| {
        style.visuals = egui::Visuals::dark();
        style.visuals.override_text_color = Some(INK);
        style.visuals.panel_fill = BACKGROUND;
        style.visuals.extreme_bg_color = SURFACE;
        style.visuals.selection.bg_fill = SELECTED;
        style.visuals.hyperlink_color = ACCENT;
        for widget in [
            &mut style.visuals.widgets.inactive,
            &mut style.visuals.widgets.noninteractive,
        ] {
            widget.bg_fill = SURFACE;
            widget.weak_bg_fill = SURFACE;
            widget.bg_stroke = Stroke::new(1.0, EDGE);
            widget.fg_stroke.color = INK;
        }
        style.visuals.widgets.hovered.bg_fill = SELECTED;
        style.visuals.widgets.hovered.weak_bg_fill = SELECTED;
        style.visuals.widgets.hovered.bg_stroke = Stroke::new(1.0, ACCENT);
        // Smooth text: no hinting (which snaps outlines to pixels), sub-pixel glyph
        // positions, and a softer coverage curve for light-on-dark text.
        style.visuals.text_options.font_hinting = false;
        style.visuals.text_options.subpixel_binning = true;
        style.visuals.text_options.color_transfer_function =
            egui::epaint::FontColorTransferFunction::Gamma(0.7);
        style.spacing.interact_size.y = 24.0;
        style.spacing.item_spacing = vec2(8.0, 8.0);
        style.spacing.button_padding = vec2(11.0, 5.0);
    });
}

fn bold_family() -> FontFamily {
    FontFamily::Name("IBM Plex Bold".into())
}

fn text(value: impl Into<String>, size: f32, color: Color32) -> RichText {
    RichText::new(value).size(size).color(color)
}

fn heading(value: impl Into<String>, size: f32, color: Color32) -> RichText {
    text(value, size, color).family(bold_family())
}

fn bold(size: f32) -> FontId {
    FontId::new(size, bold_family())
}

fn month_step(year: i32, month: u32, step: i32) -> (i32, u32) {
    let index = year * 12 + month as i32 - 1 + step;
    (index.div_euclid(12), index.rem_euclid(12) as u32 + 1)
}

fn duration_text(seconds: i64, with_seconds: bool) -> String {
    let seconds = seconds.max(0);
    let (h, m, s) = (seconds / 3600, seconds / 60 % 60, seconds % 60);
    if with_seconds {
        format!("{h:02}:{m:02}:{s:02}")
    } else if h > 0 {
        format!("{h}h {m}m")
    } else {
        format!("{}m", (seconds + 59) / 60)
    }
}

/// Prayer time as shown to the user. In 12-hour mode the source's published value is used.
fn time_of(day: &Day, id: &str, twelve: bool) -> String {
    let Some(time) = day.times.get(id) else {
        return "—".into();
    };
    if twelve {
        let suffix = if time.format("%p").to_string() == "AM" {
            "AM"
        } else {
            "PM"
        };
        let value = day
            .source_times
            .get(id)
            .cloned()
            .unwrap_or_else(|| time.format("%I:%M").to_string());
        format!("{value} {suffix}")
    } else {
        time.format("%H:%M").to_string()
    }
}

fn instant(date: NaiveDate, day: &Day, id: &str, tz: Tz) -> Option<DateTime<Utc>> {
    let time = day.times.get(id)?;
    tz.from_local_datetime(&date.and_time(*time))
        .single()
        .map(|time| time.to_utc())
}

fn format_retrieved(value: &str) -> String {
    DateTime::parse_from_rfc3339(value)
        .map(|time| {
            time.with_timezone(&Baghdad)
                .format("%d %b %Y, %H:%M")
                .to_string()
        })
        .unwrap_or_else(|_| value.into())
}

/// Paint pieces in visual left-to-right order, centred or anchored, so RTL words and
/// numbers never get reordered by a renderer without bidi support.
fn paint_parts(
    painter: &Painter,
    pos: egui::Pos2,
    align: Align,
    parts: &[(&str, FontId, Color32)],
) -> f32 {
    let galleys: Vec<_> = parts
        .iter()
        .map(|(part, font, color)| painter.layout_no_wrap((*part).into(), font.clone(), *color))
        .collect();
    let gap = 6.0;
    let width = galleys.iter().map(|galley| galley.size().x).sum::<f32>()
        + gap * galleys.len().saturating_sub(1) as f32;
    let mut x = match align {
        Align::Min => pos.x,
        Align::Center => pos.x - width / 2.0,
        Align::Max => pos.x - width,
    };
    for (galley, (_, _, color)) in galleys.into_iter().zip(parts) {
        let size = galley.size();
        painter.galley(pos2(x, pos.y - size.y / 2.0), galley, *color);
        x += size.x + gap;
    }
    width
}

/// Sorani (Iraqi) Gregorian month names. The source swaps January and December, so the
/// name is derived from the date rather than read from `source_date`.
fn kurdish_month(month: u32) -> &'static str {
    [
        "کانونی دووەم",
        "شوبات",
        "ئازار",
        "نیسان",
        "ئایار",
        "حوزەیران",
        "تەممووز",
        "ئاب",
        "ئەیلوول",
        "تشرینی یەکەم",
        "تشرینی دووەم",
        "کانونی یەکەم",
    ][(month as usize + 11) % 12]
}

/// Day, Kurdish month and year painted right-to-left.
fn paint_kurdish_date(
    painter: &Painter,
    pos: egui::Pos2,
    date: NaiveDate,
    size: f32,
    color: Color32,
) {
    let day = format!("{:02}", date.day());
    let year = date.year().to_string();
    paint_parts(
        painter,
        pos,
        Align::Center,
        &[
            (&year, FontId::proportional(size), color),
            (kurdish_month(date.month()), bold(size), color),
            (&day, FontId::proportional(size), color),
        ],
    );
}

fn card(ui: &mut Ui, height: f32) -> Rect {
    let (rect, _) = ui.allocate_exact_size(vec2(ui.available_width(), height), Sense::hover());
    ui.painter().rect(
        rect,
        14.0,
        SURFACE,
        Stroke::new(1.0, EDGE),
        egui::StrokeKind::Inside,
    );
    rect
}

impl App {
    pub fn draw(&mut self, ui: &mut Ui) {
        let today = Utc::now().with_timezone(&self.city().tz()).date_naive();
        let wide = ui.available_width() >= 850.0;
        let maximized = ui.input(|input| input.viewport().maximized.unwrap_or(false));
        let window = ui.max_rect();
        let page_name = NAV
            .iter()
            .find(|(page, _)| *page == self.page)
            .map_or("", |(_, name)| name);
        let logo = self.logo.id();
        egui::Panel::top("window-title")
            .exact_size(TITLE_HEIGHT)
            .frame(Frame::new().fill(SIDEBAR))
            .show(ui, |ui| title_bar(ui, maximized, logo, page_name));
        if wide {
            egui::Panel::left("navigation")
                .exact_size(190.0)
                .frame(Frame::new().fill(SIDEBAR).inner_margin(Margin::same(14)))
                .show(ui, |ui| self.sidebar(ui));
        }
        egui::CentralPanel::default()
            .frame(Frame::new().fill(BACKGROUND).inner_margin(Margin::same(21)))
            .show(ui, |ui| {
                if !wide {
                    ui.horizontal(|ui| {
                        for (page, label) in NAV {
                            let label = if page == Page::Month { "Month" } else { label };
                            if ui.selectable_label(self.page == page, label).clicked() {
                                self.page = page;
                            }
                        }
                    });
                    ui.add_space(4.0);
                }
                match self.page {
                    Page::Today => {
                        ScrollArea::vertical()
                            .id_salt("today-page")
                            .auto_shrink([false, false])
                            .show(ui, |ui| self.today_page(ui, today));
                    }
                    Page::Month => self.month_page(ui, today),
                    Page::Cities => self.cities_page(ui),
                    Page::Settings => {
                        ScrollArea::vertical()
                            .id_salt("settings-page")
                            .auto_shrink([false, false])
                            .show(ui, |ui| self.settings_page(ui));
                    }
                }
            });
        if !maximized {
            resize_edges(ui, window);
        }
    }

    fn sidebar(&mut self, ui: &mut Ui) {
        ui.add_space(6.0);
        for (page, label) in NAV {
            let active = self.page == page;
            if nav_item(ui, page, label, active) {
                self.page = page;
            }
        }
        ui.with_layout(Layout::bottom_up(Align::Min), |ui| {
            if self.settings.show.sidebar_countdown && self.next.target > 0 {
                let left = self.next.target - Utc::now().timestamp();
                ui.label(heading(
                    duration_text(left, self.settings.show.seconds),
                    20.0,
                    ACCENT,
                ));
                ui.horizontal(|ui| {
                    ui.label(text(&self.next.time, 13.0, MUTED));
                    ui.label(text(&self.next.prayer, 13.0, MUTED));
                });
            }
            ui.label(heading(&self.city().name_ckb, 15.0, INK));
        });
    }

    fn today_page(&mut self, ui: &mut Ui, today: NaiveDate) {
        let now = Utc::now();
        let tz = self.city().tz();
        let city = self.city();
        let day = city.day(today);
        let tomorrow = today.succ_opt().and_then(|date| city.day(date));
        let show = self.settings.show.clone();
        let twelve = self.settings.twelve_hour;

        // Header: city and change button.
        let mut change = false;
        ui.horizontal(|ui| {
            ui.vertical(|ui| {
                ui.label(heading("Today", 26.0, INK));
                if show.header_date {
                    ui.label(text(today.format("%A, %d %B %Y").to_string(), 13.0, MUTED));
                }
            });
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if ui
                    .button(heading(city.id.as_str(), 14.0, ACCENT))
                    .on_hover_text("Change city")
                    .clicked()
                {
                    change = true;
                }
                ui.label(heading(&city.name_ckb, 22.0, INK));
            });
        });
        ui.add_space(6.0);
        let city = self.city();

        // Dates card: Kurdish weekday, Kurdish Gregorian date, Hijri date.
        if show.dates_card {
            let rect = card(ui, 74.0);
            let painter = ui.painter();
            let third = rect.width() / 3.0;
            let label_y = rect.top() + 22.0;
            let value_y = rect.top() + 49.0;
            let columns = [
                ("کۆچی", rect.left() + third * 0.5),
                ("زایینی", rect.left() + third * 1.5),
                ("ڕۆژ", rect.left() + third * 2.5),
            ];
            for (label, x) in columns {
                painter.text(
                    pos2(x, label_y),
                    Align2::CENTER_CENTER,
                    label,
                    FontId::proportional(12.0),
                    FAINT,
                );
            }
            for i in 1..3 {
                let x = rect.left() + third * i as f32;
                painter.vline(x, rect.y_range().shrink(14.0), Stroke::new(1.0, EDGE));
            }
            if let Some(day) = day {
                paint_hijri_at(
                    painter,
                    pos2(columns[0].1, value_y),
                    &day.hijri_date,
                    bold(16.0),
                    INK,
                );
                paint_kurdish_date(painter, pos2(columns[1].1, value_y), today, 16.0, INK);
                let weekday = day
                    .weekday
                    .clone()
                    .unwrap_or_else(|| today.format("%A").to_string());
                painter.text(
                    pos2(columns[2].1, value_y),
                    Align2::CENTER_CENTER,
                    weekday,
                    bold(18.0),
                    ACCENT,
                );
            } else {
                painter.text(
                    rect.center(),
                    Align2::CENTER_CENTER,
                    "No saved timetable for today",
                    bold(15.0),
                    MUTED,
                );
            }
            ui.add_space(10.0);
        }

        // Countdown hero with progress since the previous prayer.
        if show.countdown {
            let (rect, _) =
                ui.allocate_exact_size(vec2(ui.available_width(), 156.0), Sense::hover());
            let painter = ui.painter();
            gradient(painter, rect);
            let left = rect.left() + 20.0;
            let right = rect.right() - 20.0;
            if self.next.target > 0 {
                let remaining = self.next.target - now.timestamp();
                let target = DateTime::from_timestamp(self.next.target, 0).unwrap_or(now);
                let is_tomorrow = target.with_timezone(&tz).date_naive() > today;
                painter.text(
                    pos2(left, rect.top() + 18.0),
                    Align2::LEFT_TOP,
                    "Time until next prayer",
                    FontId::proportional(13.0),
                    MUTED,
                );
                painter.text(
                    pos2(left, rect.top() + 38.0),
                    Align2::LEFT_TOP,
                    duration_text(remaining, show.seconds),
                    bold(46.0),
                    INK,
                );
                painter.text(
                    pos2(right, rect.top() + 22.0),
                    Align2::RIGHT_TOP,
                    &self.next.prayer,
                    bold(28.0),
                    ACCENT,
                );
                let when = if is_tomorrow {
                    format!("Tomorrow at {}", self.next.time)
                } else {
                    format!("Today at {}", self.next.time)
                };
                painter.text(
                    pos2(right, rect.top() + 66.0),
                    Align2::RIGHT_TOP,
                    when,
                    FontId::proportional(14.0),
                    MUTED,
                );

                // Previous prayer: the latest countdown prayer before now (yesterday..today).
                let previous = [today.pred_opt(), Some(today)]
                    .into_iter()
                    .flatten()
                    .filter_map(|date| city.day(date).map(|day| (date, day)))
                    .flat_map(|(date, day)| {
                        PRAYERS
                            .iter()
                            .filter(|(id, _)| *id != "sunrise")
                            .filter_map(move |(id, label)| {
                                instant(date, day, id, tz).map(|at| (at, *label))
                            })
                    })
                    .filter(|(at, _)| *at <= now)
                    .max_by_key(|(at, _)| *at);
                if show.progress {
                    let bar = Rect::from_min_max(
                        pos2(left, rect.bottom() - 34.0),
                        pos2(right, rect.bottom() - 26.0),
                    );
                    painter.rect_filled(bar, 4.0, BACKGROUND.gamma_multiply(0.8));
                    if let Some((start, label)) = previous {
                        let total = (target - start).num_seconds().max(1) as f32;
                        let done = ((now - start).num_seconds() as f32 / total).clamp(0.0, 1.0);
                        let mut fill = bar;
                        fill.set_width(bar.width() * done);
                        painter.rect_filled(fill, 4.0, ACCENT);
                        let ago =
                            format!("{} ago", duration_text((now - start).num_seconds(), false));
                        paint_parts(
                            painter,
                            pos2(left, rect.bottom() - 12.0),
                            Align::Min,
                            &[
                                (&ago, FontId::proportional(12.0), FAINT),
                                (label, FontId::proportional(12.0), FAINT),
                            ],
                        );
                        painter.text(
                            pos2(right, rect.bottom() - 12.0),
                            Align2::RIGHT_CENTER,
                            format!("{:.0}%", done * 100.0),
                            FontId::proportional(12.0),
                            FAINT,
                        );
                    }
                }
            } else {
                painter.text(
                    rect.center(),
                    Align2::CENTER_CENTER,
                    "Next prayer unavailable for this date",
                    bold(18.0),
                    MUTED,
                );
            }
            ui.add_space(10.0);
        }

        // Prayer cards, right-to-left from Fajr.
        let shown: Vec<_> = PRAYERS
            .iter()
            .filter(|(id, _)| show.sunrise || *id != "sunrise")
            .collect();
        if show.prayer_cards {
            ui.label(heading("Today's times", 16.0, INK));
            let columns = if ui.available_width() >= 760.0 {
                shown.len()
            } else if ui.available_width() >= 470.0 {
                3
            } else {
                2
            };
            let gap = 10.0;
            let width = ui.available_width();
            let cell_w = (width - gap * (columns - 1) as f32) / columns as f32;
            let cell_h = 108.0;
            let rows = shown.len().div_ceil(columns);
            let (area, _) = ui.allocate_exact_size(
                vec2(width, rows as f32 * (cell_h + gap) - gap),
                Sense::hover(),
            );
            let painter = ui.painter();
            for (index, (id, label)) in shown.iter().enumerate() {
                let col = columns - 1 - index % columns;
                let row = index / columns;
                let cell = Rect::from_min_size(
                    pos2(
                        area.left() + col as f32 * (cell_w + gap),
                        area.top() + row as f32 * (cell_h + gap),
                    ),
                    vec2(cell_w, cell_h),
                );
                let at = day.and_then(|day| instant(today, day, id, tz));
                let is_next = self.next.prayer == *label
                    && DateTime::from_timestamp(self.next.target, 0)
                        .is_some_and(|t| t.with_timezone(&tz).date_naive() == today);
                let passed = at.is_some_and(|at| at <= now);
                let (fill, stroke) = if is_next {
                    (SELECTED, ACCENT)
                } else {
                    (SURFACE, EDGE)
                };
                painter.rect(
                    cell,
                    14.0,
                    fill,
                    Stroke::new(if is_next { 1.5 } else { 1.0 }, stroke),
                    egui::StrokeKind::Inside,
                );
                if is_next {
                    let mark = Rect::from_min_size(
                        pos2(cell.left() + 14.0, cell.top() + 18.0),
                        vec2(18.0, 4.0),
                    );
                    painter.rect_filled(mark, 2.0, ACCENT);
                }
                let ink = if passed { FAINT } else { INK };
                painter.text(
                    pos2(cell.right() - 14.0, cell.top() + 12.0),
                    Align2::RIGHT_TOP,
                    *label,
                    bold(15.0),
                    if is_next { ACCENT } else { MUTED },
                );
                let main = day.map_or_else(|| "—".into(), |day| time_of(day, id, twelve));
                painter.text(
                    pos2(cell.center().x, cell.top() + 56.0),
                    Align2::CENTER_CENTER,
                    main,
                    bold(24.0),
                    ink,
                );
                let status = match at {
                    _ if *id == "sunrise" && !passed => {
                        ("Sunrise · not a prayer".to_string(), FAINT)
                    }
                    Some(_) if is_next => (
                        format!(
                            "Next · in {}",
                            duration_text(self.next.target - now.timestamp(), false)
                        ),
                        ACCENT,
                    ),
                    Some(_) if passed => ("Passed".to_string(), FAINT),
                    Some(at) => (
                        format!("In {}", duration_text((at - now).num_seconds(), false)),
                        GOOD,
                    ),
                    None => ("No time".to_string(), FAINT),
                };
                painter.text(
                    pos2(cell.center().x, cell.bottom() - 18.0),
                    Align2::CENTER_CENTER,
                    status.0,
                    FontId::proportional(12.0),
                    status.1,
                );
            }
            ui.add_space(12.0);
        }

        // Tomorrow preview.
        if show.tomorrow
            && let Some(next_day) = tomorrow
        {
            let rect = card(ui, 64.0);
            let painter = ui.painter();
            painter.text(
                pos2(rect.left() + 16.0, rect.center().y),
                Align2::LEFT_CENTER,
                "Tomorrow",
                bold(14.0),
                MUTED,
            );
            let start = rect.left() + 110.0;
            let step = (rect.width() - 126.0) / PRAYERS.len() as f32;
            for (index, (id, label)) in PRAYERS.iter().rev().enumerate() {
                let x = start + step * (index as f32 + 0.5);
                painter.text(
                    pos2(x, rect.top() + 20.0),
                    Align2::CENTER_CENTER,
                    *label,
                    FontId::proportional(12.0),
                    FAINT,
                );
                painter.text(
                    pos2(x, rect.top() + 43.0),
                    Align2::CENTER_CENTER,
                    time_of(next_day, id, twelve),
                    bold(14.0),
                    INK,
                );
            }
        }
        if day.is_some_and(|day| day.source_issue.is_some()) {
            ui.add_space(8.0);
            ui.label(text(
                "The source lists today's times out of order, so the countdown is paused.",
                13.0,
                ACCENT,
            ));
        }
        if change {
            self.page = Page::Cities;
        }
    }

    fn month_page(&mut self, ui: &mut Ui, today: NaiveDate) {
        let (year, month) = (self.year, self.month);
        self.schedule.cities[self.selected].ensure_month(year, month);
        let month = self.city().months.iter().position(|month| {
            month
                .days
                .first()
                .is_some_and(|day| (day.date.year(), day.date.month()) == (self.year, self.month))
        });
        let kurdish_name = month.map(|_| kurdish_month(self.month));
        ui.horizontal(|ui| {
            ui.vertical(|ui| {
                ui.label(heading("Monthly timetable", 24.0, INK));
                let english = NaiveDate::from_ymd_opt(self.year, self.month, 1)
                    .map_or_else(String::new, |date| date.format("%B %Y").to_string());
                ui.label(text(format!("{english} · {}", self.city().id), 13.0, MUTED));
            });
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if ui.button(" > ").on_hover_text("Next month").clicked() {
                    (self.year, self.month) = month_step(self.year, self.month, 1);
                }
                if let Some(name) = kurdish_name {
                    ui.label(heading(name, 18.0, ACCENT));
                }
                if ui.button(" < ").on_hover_text("Previous month").clicked() {
                    (self.year, self.month) = month_step(self.year, self.month, -1);
                }
                if (self.year, self.month) != (today.year(), today.month())
                    && ui.button("This month").clicked()
                {
                    (self.year, self.month) = (today.year(), today.month());
                }
                if let Some(url) =
                    month.and_then(|index| self.city().months[index].source_url.clone())
                {
                    ui.hyperlink_to("Source page", url);
                }
            });
        });
        ui.add_space(6.0);
        let Some(month) = month else {
            ui.add_space(30.0);
            ui.vertical_centered(|ui| {
                ui.label(heading("No saved timetable for this month", 17.0, MUTED));
                ui.label(text(
                    "Use Settings → Refresh timetable to download it.",
                    13.0,
                    FAINT,
                ));
            });
            return;
        };
        self.timetable(ui, today, month);
    }

    fn timetable(&mut self, ui: &mut Ui, today: NaiveDate, month: usize) {
        let tz = self.city().tz();
        let twelve = self.settings.twelve_hour;
        let days = &self.city().months[month];
        let width = ui.available_width() - ui.spacing().scroll.bar_width;
        // Visual left-to-right: six times (Isha → Fajr), Hijri, weekday, date.
        let show = self.settings.show.clone();
        let full = width >= 760.0 && show.hijri_column;
        let medium = width >= 540.0 && show.weekday_column;
        let mut fractions = vec![1.0; 6];
        if full {
            fractions.push(2.4);
        }
        if medium {
            fractions.push(1.6);
        }
        fractions.push(1.0);
        let sum = fractions.iter().sum::<f32>();
        let mut offset = 0.0;
        let centers: Vec<_> = fractions
            .iter()
            .map(|fraction| {
                let cell = width * fraction / sum;
                offset += cell;
                offset - cell / 2.0
            })
            .collect();
        ui.spacing_mut().item_spacing.y = 0.0;
        let (header, _) = ui.allocate_exact_size(vec2(width, ROW), Sense::hover());
        ui.painter().rect_filled(header, 8.0, EDGE);
        let mut columns: Vec<_> = PRAYERS.iter().rev().map(|(_, label)| *label).collect();
        if full {
            columns.push("بەرواری کۆچی");
        }
        if medium {
            columns.push("ڕۆژ");
        }
        columns.push("بەروار");
        for (label, x) in columns.into_iter().zip(&centers) {
            ui.painter().text(
                pos2(header.left() + x, header.center().y),
                Align2::CENTER_CENTER,
                label,
                bold(14.0),
                INK,
            );
        }
        let anomalies = days
            .days
            .iter()
            .filter(|day| day.source_issue.is_some())
            .count();
        let extras = &days.extra_source_rows;
        let notes = (anomalies > 0) as usize + (!extras.is_empty()) as usize;
        let table_height = (ui.available_height() - notes as f32 * 24.0).max(150.0);
        let view = (self.selected, self.year, self.month);
        let jump = self.scrolled_view != Some(view);
        let mut area = ScrollArea::vertical()
            .id_salt(view)
            .max_height(table_height)
            .auto_shrink([false, false]);
        if jump {
            let row = days
                .days
                .iter()
                .position(|day| day.date == today)
                .unwrap_or(0);
            area = area.vertical_scroll_offset(row.saturating_sub(3) as f32 * ROW);
        }
        let now = Utc::now();
        area.show_rows(ui, ROW, days.days.len(), |ui, range| {
            for index in range {
                let day = &days.days[index];
                let (row, response) = ui.allocate_exact_size(Vec2::new(width, ROW), Sense::hover());
                let current = day.date == today;
                let anomaly = day.source_issue.is_some();
                let friday = day.date.weekday() == chrono::Weekday::Fri;
                let fill = if current {
                    SELECTED
                } else if response.hovered() {
                    RAISED
                } else if index % 2 == 0 {
                    SURFACE
                } else {
                    SIDEBAR
                };
                ui.painter().rect_filled(row, 0.0, fill);
                let base = if current || anomaly {
                    ACCENT
                } else if show.dim_past && day.date < today {
                    MUTED
                } else {
                    INK
                };
                let family = if current {
                    bold_family()
                } else {
                    FontFamily::Proportional
                };
                let font = FontId::new(14.0, family.clone());
                let mut x = centers.iter();
                for (id, _) in PRAYERS.iter().rev() {
                    let center = pos2(row.left() + x.next().unwrap(), row.center().y);
                    let passed =
                        current && instant(day.date, day, id, tz).is_some_and(|at| at <= now);
                    ui.painter().text(
                        center,
                        Align2::CENTER_CENTER,
                        time_of(day, id, twelve),
                        font.clone(),
                        if passed { MUTED } else { base },
                    );
                }
                if full {
                    let center = pos2(row.left() + x.next().unwrap(), row.center().y);
                    paint_hijri_at(ui.painter(), center, &day.hijri_date, font.clone(), base);
                }
                if medium {
                    let center = pos2(row.left() + x.next().unwrap(), row.center().y);
                    let weekday = day.weekday.as_deref().unwrap_or("");
                    ui.painter().text(
                        center,
                        Align2::CENTER_CENTER,
                        weekday,
                        font.clone(),
                        if show.highlight_friday && friday && !current {
                            GOOD
                        } else {
                            base
                        },
                    );
                }
                let center = pos2(row.left() + x.next().unwrap(), row.center().y);
                let date = day.date.format("%d %b").to_string();
                ui.painter().text(
                    center,
                    Align2::CENTER_CENTER,
                    if anomaly { format!("{date} *") } else { date },
                    font,
                    base,
                );
                response.on_hover_text(day.date.format("%A %d %B %Y").to_string());
            }
        });
        ui.add_space(6.0);
        if anomalies > 0 {
            ui.label(text(
                "* The source lists times out of order on this date; no countdown is shown for it.",
                12.0,
                MUTED,
            ));
        }
        if !extras.is_empty() {
            let list: Vec<_> = extras
                .iter()
                .map(|row| row.source_date.replace(" - ", " "))
                .collect();
            ui.label(text(
                format!(
                    "The source page also contains {} row(s) with impossible dates, ignored: ",
                    extras.len()
                ),
                12.0,
                MUTED,
            ))
            .on_hover_text(list.join("\n"));
        }
        if jump {
            self.scrolled_view = Some(view);
        }
    }

    fn cities_page(&mut self, ui: &mut Ui) {
        ui.horizontal(|ui| {
            ui.label(heading("Cities", 25.0, INK));
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if ui
                    .add_enabled(
                        !self.detecting,
                        Button::new(if self.detecting {
                            "Detecting…"
                        } else {
                            "Use current location"
                        }),
                    )
                    .clicked()
                {
                    self.use_location();
                }
            });
        });
        let countries = self.schedule.countries();
        ui.horizontal(|ui| {
            ui.label(text("Country", 14.0, MUTED));
            egui::ComboBox::from_id_salt("country")
                .width(240.0)
                .selected_text(self.country.clone())
                .height(420.0)
                .show_ui(ui, |ui| {
                    for (name, _) in &countries {
                        let count = self
                            .schedule
                            .cities
                            .iter()
                            .filter(|c| c.country == *name)
                            .count();
                        ui.selectable_value(
                            &mut self.country,
                            name.clone(),
                            format!("{name}  ({count})"),
                        );
                    }
                });
            if let Some((_, ckb)) = countries.iter().find(|(name, _)| *name == self.country) {
                ui.label(heading(ckb, 15.0, ACCENT));
            }
        });
        ui.add(
            egui::TextEdit::singleline(&mut self.query)
                .hint_text("Search every country by city name in Sorani or English")
                .desired_width(f32::INFINITY),
        );
        if !self.message.is_empty() {
            ui.label(text(&self.message, 13.0, MUTED));
        }
        let query = self.query.trim().to_lowercase();
        let searching = !query.is_empty();
        let now = Utc::now();
        let mut cities: Vec<_> = self
            .schedule
            .cities
            .iter()
            .enumerate()
            .filter(|(_, city)| {
                if searching {
                    city.id.to_lowercase().contains(&query)
                        || city.name_ckb.contains(&query)
                        || city.country.to_lowercase().contains(&query)
                } else {
                    city.country == self.country
                }
            })
            .collect();
        cities.sort_by_key(|(index, city)| {
            (
                if *index == self.selected {
                    0
                } else if city.id == "Akre" {
                    1
                } else if city.id == "Duhok" {
                    2
                } else {
                    3
                },
                city.id.as_str(),
            )
        });
        let calculated = cities.iter().any(|(_, city)| city.calculated());
        let note = if calculated {
            " · times are calculated astronomically"
        } else {
            " · official Amozhgary timetable"
        };
        ui.label(text(format!("{} cities{note}", cities.len()), 13.0, MUTED));
        let mut selection = None;
        ScrollArea::vertical()
            .auto_shrink([false, false])
            .show(ui, |ui| {
                ui.spacing_mut().item_spacing.y = 4.0;
                for (index, city) in cities {
                    let active = index == self.selected;
                    let (row, response) =
                        ui.allocate_exact_size(vec2(ui.available_width(), 44.0), Sense::click());
                    let fill = if active {
                        SELECTED
                    } else if response.hovered() {
                        RAISED
                    } else {
                        SURFACE
                    };
                    let stroke = if active || response.hovered() {
                        ACCENT
                    } else {
                        EDGE
                    };
                    let painter = ui.painter();
                    painter.rect(
                        row,
                        10.0,
                        fill,
                        Stroke::new(1.0, stroke),
                        egui::StrokeKind::Inside,
                    );
                    painter.text(
                        pos2(
                            row.left() + 14.0,
                            row.center().y - if searching { 7.0 } else { 0.0 },
                        ),
                        Align2::LEFT_CENTER,
                        &city.id,
                        bold(15.0),
                        if active { ACCENT } else { INK },
                    );
                    if searching {
                        painter.text(
                            pos2(row.left() + 14.0, row.center().y + 10.0),
                            Align2::LEFT_CENTER,
                            &city.country,
                            FontId::proportional(12.0),
                            FAINT,
                        );
                    }
                    painter.text(
                        pos2(row.right() - 14.0, row.center().y),
                        Align2::RIGHT_CENTER,
                        &city.name_ckb,
                        FontId::proportional(15.0),
                        if active { ACCENT } else { MUTED },
                    );
                    let next = city.next(now);
                    if self.settings.show.city_next_prayer && next.target > 0 && row.width() > 420.0
                    {
                        let tz_note = city.tz().name().to_string();
                        paint_parts(
                            painter,
                            row.center(),
                            Align::Center,
                            &[
                                (&tz_note, FontId::proportional(12.0), FAINT),
                                (&next.time, FontId::proportional(13.0), MUTED),
                                (&next.prayer, FontId::proportional(13.0), MUTED),
                            ],
                        );
                    }
                    if response
                        .on_hover_cursor(egui::CursorIcon::PointingHand)
                        .clicked()
                    {
                        selection = Some(index);
                    }
                }
            });
        if let Some(index) = selection {
            self.choose_city(index);
            self.country = self.city().country.clone();
            self.query.clear();
            self.page = Page::Today;
        }
    }

    fn settings_page(&mut self, ui: &mut Ui) {
        ui.label(heading("Settings", 25.0, INK));
        ui.add_space(6.0);
        // Tab bar.
        ui.horizontal_wrapped(|ui| {
            ui.spacing_mut().item_spacing.x = 6.0;
            for (tab, label) in SETTINGS_TABS {
                let active = self.settings_tab == tab;
                let button = Button::new(text(label, 14.0, if active { ACCENT } else { MUTED }))
                    .fill(if active { SELECTED } else { SURFACE })
                    .stroke(Stroke::new(1.0, if active { ACCENT } else { EDGE }))
                    .corner_radius(8.0)
                    .min_size(vec2(0.0, 32.0));
                if ui.add(button).clicked() {
                    self.settings_tab = tab;
                }
            }
        });
        ui.add_space(4.0);
        ui.separator();
        ui.add_space(8.0);
        let before = self.settings.clone();
        match self.settings_tab {
            SettingsTab::Taskbar => self.settings_taskbar(ui),
            SettingsTab::Notifications => self.settings_notifications(ui),
            SettingsTab::Visibility => self.settings_visibility(ui),
            SettingsTab::Appearance => self.settings_appearance(ui),
            SettingsTab::Window => self.settings_window(ui),
            SettingsTab::Data => self.settings_data(ui),
        }
        if self.settings != before {
            self.save_settings();
        }
        if !self.message.is_empty() {
            ui.add_space(8.0);
            ui.label(text(&self.message, 13.0, ACCENT));
        }
        ui.add_space(20.0);
    }

    fn settings_taskbar(&mut self, ui: &mut Ui) {
        self.screen_picker(ui);
        let custom = self
            .screen
            .as_ref()
            .and_then(|id| self.settings.screens.get(id));
        let visible = custom.is_none_or(|screen| screen.visible);
        let preview = custom.map_or_else(
            || self.settings.panel.clone(),
            |screen| screen.panel.clone(),
        );
        group(
            ui,
            "Preview",
            "Exactly what the GNOME panel shows now.",
            |ui| {
                if visible {
                    self.panel_preview(ui, &preview);
                } else {
                    ui.label(text("Hidden on this screen", 14.0, MUTED));
                }
            },
        );
        // A screen without its own settings follows the shared ones and is edited there.
        let panel = match self.screen.clone() {
            None => &mut self.settings.panel,
            Some(id) => match self.settings.screens.get_mut(&id) {
                Some(screen) if screen.visible => &mut screen.panel,
                _ => return,
            },
        };
        group(
            ui,
            "Show in the panel",
            "Turn each part of the panel label on or off.",
            |ui| {
                switch(ui, &mut panel.show_icon, "Kati Bang icon");
                switch(ui, &mut panel.show_city, "City name");
                switch(ui, &mut panel.show_prayer, "Next prayer name");
                switch(ui, &mut panel.show_time, "Next prayer time");
                switch(ui, &mut panel.show_remaining, "Time remaining");
                ui.add_enabled_ui(panel.show_remaining, |ui| {
                    switch(ui, &mut panel.show_left_word, "Add the word “left”");
                });
            },
        );
        group(
            ui,
            "Time remaining format",
            "How the countdown is written in the panel.",
            |ui| {
                ui.add_enabled_ui(panel.show_remaining, |ui| {
                    ui.horizontal(|ui| {
                        ui.selectable_value(
                            &mut panel.remaining,
                            Remaining::Clock,
                            "10:36  (h:mm)",
                        );
                        ui.selectable_value(&mut panel.remaining, Remaining::Words, "10h 36m");
                        ui.selectable_value(&mut panel.remaining, Remaining::Minutes, "636 min");
                    });
                });
            },
        );
        let mut reset = false;
        group(
            ui,
            "Panel item",
            "Left-click opens Kati Bang. Right-click shows a menu with Show and Quit completely.",
            |ui| {
                reset = ui.button("Reset panel settings").clicked();
            },
        );
        if reset {
            match self
                .screen
                .as_ref()
                .and_then(|id| self.settings.screens.get_mut(id))
            {
                Some(screen) => screen.panel = Default::default(),
                None => self.settings.panel = Default::default(),
            }
        }
    }

    fn screen_picker(&mut self, ui: &mut Ui) {
        let screens = self.screens.clone();
        if screens.is_empty() {
            return;
        }
        group(
            ui,
            "Screens",
            "Use the same panel everywhere, or give each monitor its own.",
            |ui| {
                let settings = &mut self.settings;
                switch(
                    ui,
                    &mut settings.show_panel,
                    "Show in the taskbar / top bar",
                );
                switch(ui, &mut settings.show_tray, "Show the tray icon");
                ui.add_space(8.0);
                // One switch per monitor, visible without picking anything first.
                for screen in &screens {
                    let id = &screen.connector;
                    let main = if screen.primary { " · main" } else { "" };
                    let mut shown = self.settings.screens.get(id).is_none_or(|s| s.visible);
                    let label = format!("Show on {id} · {}{main}", screen.name);
                    if switch(ui, &mut shown, &label) {
                        let shared = self.settings.panel.clone();
                        let entry = self.settings.screens.entry(id.clone()).or_insert_with(|| {
                            ScreenPanel {
                                visible: true,
                                panel: shared.clone(),
                            }
                        });
                        entry.visible = shown;
                        // Nothing of its own left: follow the shared settings again.
                        if shown && entry.panel == shared {
                            self.settings.screens.remove(id);
                        }
                    }
                }
                ui.add_space(8.0);
                ui.label(text("Choose what each screen shows", 13.0, MUTED));
                ui.horizontal_wrapped(|ui| {
                    ui.selectable_value(&mut self.screen, None, "All screens");
                    for screen in &screens {
                        ui.selectable_value(
                            &mut self.screen,
                            Some(screen.connector.clone()),
                            screen.connector.clone(),
                        );
                    }
                });
                let Some(id) = self.screen.clone() else {
                    return;
                };
                if self.settings.screens.get(&id).is_some_and(|s| !s.visible) {
                    ui.label(text("Hidden on this screen.", 13.0, FAINT));
                    return;
                }
                let mut own = self.settings.screens.contains_key(&id);
                if switch(ui, &mut own, "Different settings for this screen") {
                    if own {
                        let screen = ScreenPanel {
                            visible: true,
                            panel: self.settings.panel.clone(),
                        };
                        self.settings.screens.insert(id, screen);
                    } else {
                        self.settings.screens.remove(&id);
                    }
                }
            },
        );
    }

    fn settings_notifications(&mut self, ui: &mut Ui) {
        let notify = &mut self.settings.notify;
        group(
            ui,
            "Notifications",
            "Shown by the desktop even while the Kati Bang window is closed.",
            |ui| {
                switch(ui, &mut notify.enabled, "Prayer notifications");
                ui.add_enabled_ui(notify.enabled, |ui| {
                    switch(ui, &mut notify.sound, "Play a sound");
                    ui.add_enabled_ui(notify.sound, |ui| {
                        ui.horizontal(|ui| {
                            for (tone, label) in [
                                (Tone::Chime, "Chime"),
                                (Tone::Bell, "Bell"),
                                (Tone::Desktop, "Desktop default"),
                            ] {
                                ui.selectable_value(&mut notify.tone, tone, label);
                            }
                            if notify.tone != Tone::Desktop && ui.button("Listen").clicked() {
                                crate::sound::play(notify.tone);
                            }
                        });
                    });
                });
            },
        );
        let mut tests: Vec<(String, String)> = Vec::new();
        let city = self.city().id.clone();
        let upcoming = self.shared.lock().unwrap().upcoming.clone();
        let tz = self.city().tz();
        let twelve = self.settings.twelve_hour;
        let notify = &mut self.settings.notify;
        group(
            ui,
            "Per prayer",
            "At the prayer time, and an optional reminder some minutes before. Use Test to see each one.",
            |ui| {
                ui.add_enabled_ui(notify.enabled, |ui| {
                    egui::Grid::new("alerts")
                        .num_columns(5)
                        .spacing([20.0, 10.0])
                        .min_row_height(30.0)
                        .show(ui, |ui| {
                            for header in [
                                "Prayer",
                                "At the time",
                                "Reminder",
                                "Minutes before",
                                "Test",
                            ] {
                                ui.label(text(header, 12.0, FAINT));
                            }
                            ui.end_row();
                            for (id, label) in PRAYERS {
                                let alert = notify.alerts.entry(id.to_string()).or_default();
                                ui.horizontal(|ui| {
                                    ui.label(heading(label, 16.0, INK));
                                    ui.label(text(crate::ticker::english(id), 12.0, FAINT));
                                });
                                switch(ui, &mut alert.at_time, "");
                                let mut on = alert.before > 0;
                                if switch(ui, &mut on, "") {
                                    alert.before = if on { 10 } else { 0 };
                                }
                                ui.add_enabled_ui(on, |ui| {
                                    ui.horizontal(|ui| {
                                        if on {
                                            ui.add(
                                                egui::DragValue::new(&mut alert.before)
                                                    .range(1..=180)
                                                    .speed(0.2)
                                                    .suffix(" min"),
                                            );
                                        } else {
                                            ui.label(text("off", 13.0, FAINT));
                                        }
                                        for minutes in [5, 10, 15, 30] {
                                            if ui.small_button(format!("{minutes}")).clicked() {
                                                alert.before = minutes;
                                            }
                                        }
                                    });
                                });
                                ui.horizontal(|ui| {
                                    let next = upcoming.iter().find(|item| item.id == id);
                                    let time = next.map_or_else(
                                        || "—".into(),
                                        |item| {
                                            crate::ticker::clock(
                                                item.target,
                                                tz,
                                                twelve,
                                                item.source_time.as_deref(),
                                            )
                                        },
                                    );
                                    if ui
                                        .button("Test")
                                        .on_hover_text("Notification at the prayer time")
                                        .clicked()
                                    {
                                        tests.push((
                                            format!("{label} · {time}"),
                                            format!(
                                                "It is time for {} in {city}.",
                                                crate::ticker::english(id)
                                            ),
                                        ));
                                    }
                                    if ui
                                        .button("Test reminder")
                                        .on_hover_text("Reminder before the prayer")
                                        .clicked()
                                    {
                                        let minutes = alert.before.max(10);
                                        tests.push((
                                            format!("{label} · {time}"),
                                            format!(
                                                "{} in {minutes} minutes in {city}.",
                                                crate::ticker::english(id)
                                            ),
                                        ));
                                    }
                                });
                                ui.end_row();
                            }
                        });
                });
            },
        );
        let mut all = None;
        group(ui, "Quick actions", "", |ui| {
            ui.horizontal_wrapped(|ui| {
                if ui.button("All at the time").clicked() {
                    all = Some((true, None));
                }
                if ui.button("All 10 minutes before").clicked() {
                    all = Some((true, Some(10)));
                }
                if ui.button("No reminders before").clicked() {
                    all = Some((true, Some(0)));
                }
                if ui.button("Turn all off").clicked() {
                    all = Some((false, Some(0)));
                }
            });
        });
        if let Some((at_time, before)) = all {
            for (id, alert) in self.settings.notify.alerts.iter_mut() {
                if id != "sunrise" || !at_time {
                    alert.at_time = at_time;
                }
                if let Some(before) = before {
                    alert.before = if id == "sunrise" && before > 0 {
                        alert.before
                    } else {
                        before
                    };
                }
            }
        }
        if !tests.is_empty() {
            let notify = &self.settings.notify;
            let sound = notify.sound.then_some(notify.tone);
            std::thread::spawn(move || {
                if let Ok(connection) = zbus::blocking::Connection::session() {
                    for (summary, body) in tests {
                        crate::ticker::notify(&connection, &summary, &body, sound);
                    }
                }
            });
            self.message = "Test notification sent.".into();
        }
    }

    fn settings_visibility(&mut self, ui: &mut Ui) {
        let show = &mut self.settings.show;
        group(
            ui,
            "Today page",
            "Choose which parts of the Today page are shown.",
            |ui| {
                switch(ui, &mut show.header_date, "English date under the title");
                switch(
                    ui,
                    &mut show.dates_card,
                    "Dates card (Hijri, Kurdish date, weekday)",
                );
                switch(ui, &mut show.countdown, "Countdown card");
                ui.add_enabled_ui(show.countdown, |ui| {
                    switch(ui, &mut show.seconds, "Seconds in the countdown");
                    switch(ui, &mut show.progress, "Progress since the previous prayer");
                });
                switch(ui, &mut show.prayer_cards, "Today's prayer cards");
                ui.add_enabled_ui(show.prayer_cards, |ui| {
                    switch(ui, &mut show.sunrise, "Sunrise card")
                });
                switch(ui, &mut show.tomorrow, "Tomorrow's times");
            },
        );
        group(
            ui,
            "Monthly timetable",
            "Columns and highlights in the month table.",
            |ui| {
                switch(ui, &mut show.hijri_column, "Hijri date column");
                switch(ui, &mut show.weekday_column, "Weekday column");
                switch(ui, &mut show.dim_past, "Dim past days");
                switch(ui, &mut show.highlight_friday, "Highlight Fridays");
            },
        );
        group(ui, "Elsewhere", "", |ui| {
            switch(
                ui,
                &mut show.sidebar_countdown,
                "Countdown at the bottom of the sidebar",
            );
            switch(
                ui,
                &mut show.city_next_prayer,
                "Next prayer in the city list",
            );
        });
        let mut reset = false;
        group(ui, "", "", |ui| {
            reset = ui.button("Show everything").clicked()
        });
        if reset {
            self.settings.show = Default::default();
        }
    }

    fn settings_appearance(&mut self, ui: &mut Ui) {
        group(
            ui,
            "Time format",
            "Used in the app, the panel and notifications.",
            |ui| {
                ui.horizontal(|ui| {
                    ui.selectable_value(&mut self.settings.twelve_hour, false, "24-hour  (17:48)");
                    ui.selectable_value(
                        &mut self.settings.twelve_hour,
                        true,
                        "12-hour  (05:48 PM)",
                    );
                });
            },
        );
        group(ui, "Interface size", "Scale text and controls.", |ui| {
            let mut follow = self.settings.zoom.is_none();
            if switch(ui, &mut follow, "Follow the desktop text size") {
                self.settings.zoom = if follow { None } else { Some(self.zoom) };
            }
            if let Some(zoom) = &mut self.settings.zoom {
                ui.add(
                    egui::Slider::new(zoom, 0.8..=1.6)
                        .step_by(0.05)
                        .text("scale"),
                );
            } else {
                ui.label(text(
                    format!("Desktop text scale: {:.2}×", self.zoom),
                    13.0,
                    FAINT,
                ));
            }
        });
        group(ui, "Fonts", "", |ui| {
            ui.label(text(
                "Kurdish and Arabic: Zain (Google Fonts) · Latin: IBM Plex Sans",
                13.0,
                MUTED,
            ));
            ui.label(heading(
                "کاتەکانی بانگ  بەیانی  نیوەڕۆ  عەسر  مەغریب  عیشاء",
                18.0,
                INK,
            ));
        });
    }

    fn settings_window(&mut self, ui: &mut Ui) {
        group(ui, "Window", "", |ui| {
            switch(
                ui,
                &mut self.settings.close_to_background,
                "Closing the window keeps Kati Bang running in the background",
            );
            ui.label(text(
                "Needed for the panel countdown and notifications. Use Quit to stop completely.",
                12.0,
                FAINT,
            ));
        });
        let mut autostart = self.dirs.autostart().exists();
        let mut changed = false;
        group(ui, "Startup", "", |ui| {
            changed = switch(ui, &mut autostart, "Start in the background at login");
        });
        if changed && let Err(error) = self.dirs.set_autostart(autostart) {
            self.message = format!("Could not change start-at-login · {error}");
        }
        let mut quit = false;
        let mut force = false;
        group(
            ui,
            "Quit",
            "Stops the countdown and notifications until you open Kati Bang again or log in. Force stop ends the process immediately, even if something is stuck.",
            |ui| {
                ui.horizontal(|ui| {
                    quit = ui.button("Quit Kati Bang completely").clicked();
                    force = ui
                        .add(
                            Button::new(text("Force stop", 14.0, Color32::WHITE))
                                .fill(Color32::from_rgb(143, 54, 61)),
                        )
                        .on_hover_text("End Kati Bang immediately")
                        .clicked();
                });
            },
        );
        if force {
            crate::force_stop();
        }
        if quit {
            let ctx = ui.ctx().clone();
            self.quit(&ctx);
        }
    }

    fn settings_data(&mut self, ui: &mut Ui) {
        let city = self.city();
        let first = city
            .months
            .iter()
            .flat_map(|m| m.days.first())
            .map(|d| d.date)
            .min();
        let last = city
            .months
            .iter()
            .flat_map(|m| m.days.last())
            .map(|d| d.date)
            .max();
        let source = match &city.location {
            Some(location) => format!(
                "Calculated · {}{}",
                location.method.label(),
                if location.asr == crate::calc::Asr::Hanafi {
                    " · Hanafi Asr"
                } else {
                    ""
                }
            ),
            None => "Amozhgary (amozhgary.tv)".to_string(),
        };
        let mut rows = vec![
            ("City", format!("{}, {}", city.id, city.country)),
            ("Source", source),
            ("Timezone", city.tz().name().to_string()),
        ];
        if let Some(location) = &city.location {
            rows.push((
                "Coordinates",
                format!("{:.4}, {:.4}", location.latitude, location.longitude),
            ));
            rows.push((
                "Hijri date",
                "Tabular calendar; may differ by a day from moon sighting".into(),
            ));
        } else {
            rows.push((
                "Retrieved",
                city.retrieved_at
                    .as_deref()
                    .map_or_else(|| "Unknown".into(), format_retrieved),
            ));
            rows.push((
                "Coverage",
                match (first, last) {
                    (Some(a), Some(b)) => format!(
                        "{} – {} ({} months)",
                        a.format("%d %b %Y"),
                        b.format("%d %b %Y"),
                        city.months.len()
                    ),
                    _ => "None".into(),
                },
            ));
        }
        rows.push((
            "Cities available",
            format!(
                "{} in {} countries",
                self.schedule.cities.len(),
                self.schedule.countries().len()
            ),
        ));
        rows.push(("Version", env!("CARGO_PKG_VERSION").into()));
        group(ui, "Timetable data", "", |ui| {
            egui::Grid::new("data-grid")
                .num_columns(2)
                .spacing([24.0, 8.0])
                .show(ui, |ui| {
                    for (label, value) in rows {
                        ui.label(text(label, 13.0, MUTED));
                        ui.label(text(value, 13.0, INK));
                        ui.end_row();
                    }
                });
        });
        if !self.city().calculated() {
            let refreshing = self.refreshing.contains(&self.city().id);
            let mut refresh = false;
            let url = self.city().source_url.clone();
            group(
                ui,
                "Update",
                "Download the latest timetable for this city.",
                |ui| {
                    ui.horizontal(|ui| {
                        refresh = ui
                            .add_enabled(
                                !refreshing,
                                Button::new(if refreshing {
                                    "Refreshing…"
                                } else {
                                    "Refresh timetable"
                                }),
                            )
                            .clicked();
                        ui.hyperlink_to("Open the source timetable", url);
                    });
                },
            );
            if refresh {
                self.refresh();
            }
        }
    }

    /// The panel label, drawn piece by piece in the same left-to-right order.
    fn panel_preview(&self, ui: &mut Ui, panel: &Panel) {
        let now = Utc::now().timestamp();
        Frame::new()
            .fill(Color32::BLACK)
            .corner_radius(8.0)
            .inner_margin(Margin::symmetric(14, 8))
            .show(ui, |ui| {
                ui.horizontal(|ui| {
                    ui.spacing_mut().item_spacing.x = 6.0;
                    if self.next.target == 0 {
                        ui.label(text("Kati Bang · —", 14.0, Color32::WHITE));
                        return;
                    }
                    if panel.show_icon {
                        ui.add(egui::Image::from_texture((
                            self.logo.id(),
                            vec2(16.0, 16.0),
                        )));
                    }
                    if panel.show_city {
                        ui.label(text(&self.city().name_ckb, 14.0, Color32::WHITE));
                    }
                    if panel.show_prayer {
                        ui.label(text(&self.next.prayer, 14.0, Color32::WHITE));
                    }
                    if panel.show_time {
                        let shared = self.shared.lock().unwrap();
                        ui.label(text(
                            crate::ticker::status(&shared, now).time,
                            14.0,
                            Color32::WHITE,
                        ));
                    }
                    if panel.show_remaining {
                        let remaining = crate::settings::remaining_text(
                            self.next.target - now,
                            panel.remaining,
                        );
                        let any = panel.show_city || panel.show_prayer || panel.show_time;
                        let left = if panel.show_left_word {
                            format!("{remaining} left")
                        } else {
                            remaining
                        };
                        ui.label(text(
                            if any { format!("· {left}") } else { left },
                            14.0,
                            Color32::WHITE,
                        ));
                    }
                });
            });
    }
}

#[derive(Clone, Copy, PartialEq)]
pub enum SettingsTab {
    Taskbar,
    Notifications,
    Visibility,
    Appearance,
    Window,
    Data,
}

const SETTINGS_TABS: [(SettingsTab, &str); 6] = [
    (SettingsTab::Taskbar, "Taskbar"),
    (SettingsTab::Notifications, "Notifications"),
    (SettingsTab::Visibility, "Visibility"),
    (SettingsTab::Appearance, "Appearance"),
    (SettingsTab::Window, "Window & startup"),
    (SettingsTab::Data, "Data & about"),
];

/// A sidebar entry: accent bar when active, small line icon, label.
fn nav_item(ui: &mut Ui, page: Page, label: &str, active: bool) -> bool {
    let (rect, response) = ui.allocate_exact_size(vec2(ui.available_width(), 40.0), Sense::click());
    let painter = ui.painter();
    if active || response.hovered() {
        painter.rect_filled(rect, 10.0, if active { SELECTED } else { SURFACE });
    }
    if active {
        let bar = Rect::from_center_size(pos2(rect.left() + 2.0, rect.center().y), vec2(3.0, 18.0));
        painter.rect_filled(bar, 2.0, ACCENT);
    }
    let ink = if active { ACCENT } else { MUTED };
    nav_icon(
        painter,
        page,
        pos2(rect.left() + 20.0, rect.center().y),
        ink,
    );
    painter.text(
        pos2(rect.left() + 36.0, rect.center().y),
        Align2::LEFT_CENTER,
        label,
        FontId::proportional(13.5),
        if active { INK } else { MUTED },
    );
    response
        .on_hover_cursor(egui::CursorIcon::PointingHand)
        .clicked()
}

fn nav_icon(painter: &Painter, page: Page, c: egui::Pos2, color: Color32) {
    let stroke = Stroke::new(1.4, color);
    let line = |a: (f32, f32), b: (f32, f32)| {
        painter.line_segment([c + vec2(a.0, a.1), c + vec2(b.0, b.1)], stroke);
    };
    match page {
        // Clock.
        Page::Today => {
            painter.circle_stroke(c, 7.0, stroke);
            line((0.0, 0.0), (0.0, -4.0));
            line((0.0, 0.0), (3.0, 1.5));
        }
        // Calendar.
        Page::Month => {
            let frame = Rect::from_center_size(c + vec2(0.0, 0.5), vec2(14.0, 13.0));
            painter.rect_stroke(frame, 2.5, stroke, egui::StrokeKind::Middle);
            line((-7.0, -2.0), (7.0, -2.0));
            line((-3.5, -8.0), (-3.5, -5.0));
            line((3.5, -8.0), (3.5, -5.0));
        }
        // Map pin.
        Page::Cities => {
            painter.circle_stroke(c + vec2(0.0, -2.0), 5.5, stroke);
            painter.circle_filled(c + vec2(0.0, -2.0), 1.8, color);
            line((-4.2, 1.8), (0.0, 8.0));
            line((4.2, 1.8), (0.0, 8.0));
        }
        // Sliders.
        Page::Settings => {
            for (y, x) in [(-5.0, 2.5), (0.0, -3.0), (5.0, 1.0)] {
                line((-7.0, y), (7.0, y));
                painter.circle_filled(c + vec2(x, y), 2.4, color);
            }
        }
    }
}

/// A rounded card with a soft diagonal warm-to-surface gradient.
fn gradient(painter: &Painter, rect: Rect) {
    let warm = Color32::from_rgb(64, 42, 40);
    let mut mesh = egui::Mesh::default();
    let inner = rect.shrink(1.0);
    let radius = 15.0;
    let mut points = Vec::new();
    for (corner, start) in [
        (pos2(inner.left() + radius, inner.top() + radius), 180.0_f32),
        (pos2(inner.right() - radius, inner.top() + radius), 270.0),
        (pos2(inner.right() - radius, inner.bottom() - radius), 0.0),
        (pos2(inner.left() + radius, inner.bottom() - radius), 90.0),
    ] {
        for step in 0..=8 {
            let angle = (start + step as f32 * 90.0 / 8.0).to_radians();
            points.push(corner + vec2(angle.cos(), angle.sin()) * radius);
        }
    }
    let shade = |p: egui::Pos2| {
        let x = (p.x - inner.left()) / inner.width();
        let y = (p.y - inner.top()) / inner.height();
        warm.lerp_to_gamma(SURFACE, ((x + y) * 0.6).clamp(0.0, 1.0))
    };
    mesh.colored_vertex(inner.center(), shade(inner.center()));
    for point in &points {
        mesh.colored_vertex(*point, shade(*point));
    }
    let count = points.len() as u32;
    for i in 0..count {
        mesh.add_triangle(0, 1 + i, 1 + (i + 1) % count);
    }
    painter.add(mesh);
    painter.rect_stroke(
        rect,
        16.0,
        Stroke::new(1.0, ACCENT.gamma_multiply(0.35)),
        egui::StrokeKind::Inside,
    );
}

/// A titled card grouping related settings.
fn group(ui: &mut Ui, title: &str, hint: &str, add: impl FnOnce(&mut Ui)) {
    Frame::new()
        .fill(SURFACE)
        .stroke(Stroke::new(1.0, EDGE))
        .corner_radius(12.0)
        .inner_margin(Margin::same(16))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            if !title.is_empty() {
                ui.label(heading(title, 16.0, INK));
            }
            if !hint.is_empty() {
                ui.label(text(hint, 12.5, FAINT));
            }
            if !title.is_empty() || !hint.is_empty() {
                ui.add_space(6.0);
            }
            add(ui);
        });
    ui.add_space(10.0);
}

/// An on/off toggle switch with a label. Returns true when changed.
fn switch(ui: &mut Ui, on: &mut bool, label: &str) -> bool {
    let mut changed = false;
    ui.horizontal(|ui| {
        let size = vec2(38.0, 20.0);
        let (rect, mut response) = ui.allocate_exact_size(size, Sense::click());
        if response.clicked() {
            *on = !*on;
            changed = true;
            response.mark_changed();
        }
        let t = ui.ctx().animate_bool_responsive(response.id, *on);
        let enabled = ui.is_enabled();
        let track = if *on {
            ACCENT.gamma_multiply(0.85)
        } else {
            EDGE
        };
        let track = if enabled {
            track
        } else {
            track.gamma_multiply(0.4)
        };
        let painter = ui.painter();
        painter.rect_filled(rect, 10.0, track);
        let x = egui::lerp(rect.left() + 10.0..=rect.right() - 10.0, t);
        painter.circle_filled(
            pos2(x, rect.center().y),
            7.5,
            if enabled { INK } else { MUTED },
        );
        if !label.is_empty() {
            let label = ui.label(text(label, 14.0, if enabled { INK } else { FAINT }));
            if label.interact(Sense::click()).clicked() && enabled {
                *on = !*on;
                changed = true;
            }
        }
        response.on_hover_cursor(egui::CursorIcon::PointingHand);
    });
    changed
}

#[allow(dead_code)]
fn section(ui: &mut Ui, title: &str) {
    ui.label(heading(title, 15.0, INK));
    ui.add_space(2.0);
}

fn paint_hijri_at(
    painter: &Painter,
    center: egui::Pos2,
    value: &str,
    font: FontId,
    color: Color32,
) {
    paint_hijri(painter, center, value, font, color);
}

// Draw numeric fields independently of the Arabic month so every digit stays in order.
fn paint_hijri(painter: &Painter, center: egui::Pos2, value: &str, font: FontId, color: Color32) {
    if let Some((day, remainder)) = value.split_once(' ')
        && let Some((month, year)) = remainder.rsplit_once(' ')
        && let Some(day_number) = day.strip_suffix('ی')
    {
        let parts = [(year, 0.0), (month, 5.0), (day_number, 5.0), ("ی", 0.0)];
        let galleys = parts.map(|(part, gap)| {
            (
                painter.layout_no_wrap(part.into(), font.clone(), color),
                gap,
            )
        });
        let width = galleys
            .iter()
            .map(|(galley, gap)| galley.size().x + gap)
            .sum::<f32>();
        let mut x = center.x - width / 2.0;
        for (galley, gap) in galleys {
            x += gap;
            let size = galley.size();
            painter.galley(pos2(x, center.y - size.y / 2.0), galley, color);
            x += size.x;
        }
    } else {
        painter.text(center, Align2::CENTER_CENTER, value, font, color);
    }
}

const TITLE_HEIGHT: f32 = 44.0;

/// Client-side title bar: app identity on the left, the current page in the middle,
/// and flat full-height window buttons on the right (close turns red on hover).
fn title_bar(ui: &mut Ui, maximized: bool, logo: egui::TextureId, page: &str) {
    use egui::ViewportCommand;
    let (bar, _) = ui.allocate_exact_size(vec2(ui.available_width(), TITLE_HEIGHT), Sense::hover());
    let button_w = 46.0;
    let buttons = Rect::from_min_max(pos2(bar.right() - button_w * 3.0, bar.top()), bar.max);

    // Drag anywhere that is not a button; double-click toggles maximize.
    let drag_area =
        Rect::from_min_max(bar.min + vec2(0.0, 4.0), pos2(buttons.left(), bar.bottom()));
    let drag = ui.interact(
        drag_area,
        ui.scope_id().with("title-drag"),
        Sense::click_and_drag(),
    );
    if drag.double_clicked() {
        ui.ctx()
            .send_viewport_cmd(ViewportCommand::Maximized(!maximized));
    } else if drag.drag_started_by(egui::PointerButton::Primary) {
        ui.ctx().send_viewport_cmd(ViewportCommand::StartDrag);
    }
    if drag.secondary_clicked() {
        ui.ctx().send_viewport_cmd(ViewportCommand::Minimized(true));
    }

    let painter = ui.painter();
    painter.hline(bar.x_range(), bar.bottom() - 0.5, Stroke::new(1.0, EDGE));
    let icon = Rect::from_center_size(pos2(bar.left() + 24.0, bar.center().y), vec2(22.0, 22.0));
    painter.image(
        logo,
        icon,
        Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)),
        Color32::WHITE,
    );
    let name = painter.text(
        pos2(icon.right() + 10.0, bar.center().y),
        Align2::LEFT_CENTER,
        "Kati Bang",
        bold(14.0),
        INK,
    );
    painter.text(
        pos2(name.right() + 10.0, bar.center().y),
        Align2::LEFT_CENTER,
        "کاتەکانی بانگ",
        FontId::proportional(14.0),
        FAINT,
    );
    if !page.is_empty() {
        painter.text(
            bar.center(),
            Align2::CENTER_CENTER,
            page,
            FontId::proportional(13.0),
            MUTED,
        );
    }

    // Window buttons, right to left: close, maximize/restore, minimize.
    let controls = [
        ("Close", ViewportCommand::Close),
        (
            if maximized { "Restore" } else { "Maximize" },
            ViewportCommand::Maximized(!maximized),
        ),
        ("Minimize", ViewportCommand::Minimized(true)),
    ];
    for (index, (label, command)) in controls.into_iter().enumerate() {
        let rect = Rect::from_min_size(
            pos2(bar.right() - button_w * (index + 1) as f32, bar.top()),
            vec2(button_w, TITLE_HEIGHT - 1.0),
        );
        let response = ui
            .interact(
                rect,
                ui.scope_id().with(("window-button", index)),
                Sense::click(),
            )
            .on_hover_text(label);
        let hovered = response.hovered();
        let pressed = response.is_pointer_button_down_on();
        let (fill, ink) = match (index, hovered, pressed) {
            (0, true, true) => (Color32::from_rgb(160, 30, 40), Color32::WHITE),
            (0, true, false) => (Color32::from_rgb(196, 43, 28), Color32::WHITE),
            (_, true, true) => (EDGE, INK),
            (_, true, false) => (RAISED, INK),
            _ => (Color32::TRANSPARENT, MUTED),
        };
        let painter = ui.painter();
        painter.rect_filled(rect, 0.0, fill);
        // Snap glyphs to the pixel grid so 1px lines stay crisp.
        let c = pos2(
            painter.round_to_pixel_center(rect.center().x),
            painter.round_to_pixel_center(rect.center().y),
        );
        let stroke = Stroke::new(1.0, ink);
        match index {
            0 => {
                let d = 5.0;
                painter.line_segment([c + vec2(-d, -d), c + vec2(d, d)], stroke);
                painter.line_segment([c + vec2(-d, d), c + vec2(d, -d)], stroke);
            }
            1 if maximized => {
                let back = Rect::from_min_size(c + vec2(-3.0, -6.0), vec2(9.0, 9.0));
                let front = Rect::from_min_size(c + vec2(-6.0, -3.0), vec2(9.0, 9.0));
                painter.rect_stroke(back, 1.0, stroke, egui::StrokeKind::Middle);
                painter.rect_filled(
                    front,
                    1.0,
                    if fill == Color32::TRANSPARENT {
                        SIDEBAR
                    } else {
                        fill
                    },
                );
                painter.rect_stroke(front, 1.0, stroke, egui::StrokeKind::Middle);
            }
            1 => {
                let square = Rect::from_center_size(c, vec2(10.0, 10.0));
                painter.rect_stroke(square, 1.0, stroke, egui::StrokeKind::Middle);
            }
            _ => {
                painter.line_segment([c + vec2(-5.0, 0.0), c + vec2(5.0, 0.0)], stroke);
            }
        }
        if response.clicked() {
            ui.ctx().send_viewport_cmd(command);
        }
    }
}

fn resize_edges(ui: &mut Ui, window: Rect) {
    use egui::{CursorIcon as Cursor, ResizeDirection as Direction, ViewportCommand};
    let (l, t, r, b) = (window.left(), window.top(), window.right(), window.bottom());
    let w = 5.0;
    for (direction, cursor, min, max) in [
        (
            Direction::North,
            Cursor::ResizeVertical,
            pos2(l + w, t),
            pos2(r - w, t + w),
        ),
        (
            Direction::South,
            Cursor::ResizeVertical,
            pos2(l + w, b - w),
            pos2(r - w, b),
        ),
        (
            Direction::West,
            Cursor::ResizeHorizontal,
            pos2(l, t + w),
            pos2(l + w, b - w),
        ),
        (
            Direction::East,
            Cursor::ResizeHorizontal,
            pos2(r - w, t + w),
            pos2(r, b - w),
        ),
        (
            Direction::NorthWest,
            Cursor::ResizeNwSe,
            pos2(l, t),
            pos2(l + w, t + w),
        ),
        (
            Direction::NorthEast,
            Cursor::ResizeNeSw,
            pos2(r - w, t),
            pos2(r, t + w),
        ),
        (
            Direction::SouthWest,
            Cursor::ResizeNeSw,
            pos2(l, b - w),
            pos2(l + w, b),
        ),
        (
            Direction::SouthEast,
            Cursor::ResizeNwSe,
            pos2(r - w, b - w),
            pos2(r, b),
        ),
    ] {
        let edge = ui
            .interact(
                Rect::from_min_max(min, max),
                ui.scope_id().with(format!("{direction:?}")),
                Sense::drag(),
            )
            .on_hover_cursor(cursor);
        if edge.drag_started_by(egui::PointerButton::Primary) {
            ui.ctx()
                .send_viewport_cmd(ViewportCommand::BeginResize(direction));
        }
    }
}
