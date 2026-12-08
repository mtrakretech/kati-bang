use crate::{App, Event, schedule::PRAYERS};
use chrono::{Datelike, NaiveDate, Utc};
use chrono_tz::Asia::Baghdad;
use eframe::egui::{
    self, Align, Align2, Button, Color32, FontData, FontFamily, FontId, Frame, Layout, Margin,
    Rect, RichText, ScrollArea, Sense, Stroke, Ui, Vec2, pos2, vec2,
};

const BACKGROUND: Color32 = Color32::from_rgb(14, 17, 23);
const SIDEBAR: Color32 = Color32::from_rgb(20, 24, 32);
const SURFACE: Color32 = Color32::from_rgb(25, 30, 40);
const INK: Color32 = Color32::from_rgb(239, 240, 246);
const MUTED: Color32 = Color32::from_rgb(161, 172, 193);
const EDGE: Color32 = Color32::from_rgb(47, 55, 70);
const SELECTED: Color32 = Color32::from_rgb(57, 37, 34);
const ACCENT: Color32 = Color32::from_rgb(255, 164, 113);

#[derive(Clone, Copy, PartialEq)]
pub enum Page {
    Today,
    Cities,
    Settings,
}

const NAV: [(Page, &str); 3] = [
    (Page::Today, "Prayer times"),
    (Page::Cities, "Cities"),
    (Page::Settings, "Settings"),
];

pub fn configure(ctx: &egui::Context) {
    let mut fonts = egui::FontDefinitions::default();
    for (name, bytes) in [
        (
            "IBM Plex Medium",
            include_bytes!("../assets/IBMPlexSansArabic-Medium.ttf").as_slice(),
        ),
        (
            "IBM Plex Bold",
            include_bytes!("../assets/IBMPlexSansArabic-Bold.ttf").as_slice(),
        ),
    ] {
        fonts
            .font_data
            .insert(name.into(), FontData::from_static(bytes).into());
    }
    let family = fonts.families.entry(FontFamily::Proportional).or_default();
    family.insert(0, "IBM Plex Medium".into());
    let mut bold_fonts = vec!["IBM Plex Bold".into()];
    bold_fonts.extend(family.iter().cloned());
    fonts.families.insert(bold_family(), bold_fonts);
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

fn month_step(year: i32, month: u32, step: i32) -> (i32, u32) {
    let index = year * 12 + month as i32 - 1 + step;
    (index.div_euclid(12), index.rem_euclid(12) as u32 + 1)
}

impl App {
    pub fn draw(&mut self, ui: &mut Ui) {
        let today = Utc::now().with_timezone(&Baghdad).date_naive();
        let wide = ui.available_width() >= 850.0;
        let maximized = ui.input(|input| input.viewport().maximized.unwrap_or(false));
        let window = ui.max_rect();
        egui::Panel::top("window-title")
            .exact_size(40.0)
            .frame(Frame::new().fill(SIDEBAR))
            .show(ui, |ui| title_bar(ui, maximized));
        if wide {
            egui::Panel::left("navigation")
                .exact_size(170.0)
                .frame(Frame::new().fill(SIDEBAR).inner_margin(Margin::same(14)))
                .show(ui, |ui| {
                    ui.add_space(8.0);
                    ui.horizontal(|ui| {
                        ui.add(egui::Image::from_texture((
                            self.logo.id(),
                            vec2(31.0, 31.0),
                        )));
                        ui.label(heading("Kati Bang", 17.0, INK));
                    });
                    ui.add_space(21.0);
                    for (page, label) in NAV {
                        let active = self.page == page;
                        let button =
                            Button::new(text(label, 14.0, if active { ACCENT } else { MUTED }))
                                .min_size(vec2(ui.available_width(), 36.0))
                                .fill(if active { SELECTED } else { SIDEBAR })
                                .stroke(Stroke::NONE);
                        if ui.add(button).clicked() {
                            self.page = page;
                        }
                    }
                    ui.with_layout(Layout::bottom_up(Align::Min), |ui| {
                        ui.label(text(&self.city().name_ckb, 15.0, MUTED));
                    });
                });
        }
        egui::CentralPanel::default()
            .frame(Frame::new().fill(BACKGROUND).inner_margin(Margin::same(21)))
            .show(ui, |ui| {
                if !wide {
                    ui.horizontal(|ui| {
                        for (page, label) in NAV {
                            if ui.selectable_label(self.page == page, label).clicked() {
                                self.page = page;
                            }
                        }
                    });
                }
                match self.page {
                    Page::Today => {
                        // Keep the timetable usable in short windows by scrolling the page.
                        const TABLE_MIN: f32 = 240.0;
                        let fixed = 236.0 + 96.0;
                        if ui.available_height() >= fixed + TABLE_MIN {
                            self.dashboard_header(ui, today);
                            self.overview(ui, today);
                            ui.add_space(10.0);
                            self.timetable(ui, today, None);
                        } else {
                            ScrollArea::vertical()
                                .id_salt("today-page")
                                .auto_shrink([false, false])
                                .show(ui, |ui| {
                                    self.dashboard_header(ui, today);
                                    self.overview(ui, today);
                                    ui.add_space(10.0);
                                    self.timetable(ui, today, Some(TABLE_MIN));
                                });
                        }
                    }
                    Page::Cities => self.cities_page(ui),
                    Page::Settings => self.settings_page(ui),
                }
            });
        if !maximized {
            resize_edges(ui, window);
        }
    }

    fn dashboard_header(&mut self, ui: &mut Ui, today: NaiveDate) {
        ui.horizontal(|ui| {
            ui.vertical(|ui| {
                ui.label(heading("Prayer times", 26.0, INK));
                ui.label(text(today.format("%A, %d %B %Y").to_string(), 13.0, MUTED));
            });
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if ui
                    .button(heading(&self.city().name_ckb, 15.0, ACCENT))
                    .on_hover_text("Change city")
                    .clicked()
                {
                    self.page = Page::Cities;
                }
            });
        });
        ui.add_space(6.0);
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
        ui.add(
            egui::TextEdit::singleline(&mut self.query)
                .hint_text("Search by city name in Sorani or English")
                .desired_width(f32::INFINITY),
        );
        if !self.message.is_empty() {
            ui.label(text(&self.message, 13.0, MUTED));
        }
        let query = self.query.trim().to_lowercase();
        let mut cities: Vec<_> = self
            .schedule
            .cities
            .iter()
            .enumerate()
            .filter(|(_, city)| {
                city.id.to_lowercase().contains(&query) || city.name_ckb.contains(&query)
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
        let mut selection = None;
        ui.label(text(
            format!("{} of {} cities", cities.len(), self.schedule.cities.len()),
            13.0,
            MUTED,
        ));
        ScrollArea::vertical()
            .auto_shrink([false, false])
            .show(ui, |ui| {
                ui.spacing_mut().item_spacing.y = 4.0;
                for (index, city) in cities {
                    let active = index == self.selected;
                    let (row, response) =
                        ui.allocate_exact_size(vec2(ui.available_width(), 38.0), Sense::click());
                    let fill = if active {
                        SELECTED
                    } else if response.hovered() {
                        SIDEBAR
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
                        8.0,
                        fill,
                        Stroke::new(1.0, stroke),
                        egui::StrokeKind::Inside,
                    );
                    painter.text(
                        pos2(row.left() + 14.0, row.center().y),
                        Align2::LEFT_CENTER,
                        &city.id,
                        FontId::new(15.0, bold_family()),
                        if active { ACCENT } else { INK },
                    );
                    painter.text(
                        pos2(row.right() - 14.0, row.center().y),
                        Align2::RIGHT_CENTER,
                        &city.name_ckb,
                        FontId::proportional(15.0),
                        if active { ACCENT } else { MUTED },
                    );
                    if active {
                        painter.text(
                            row.center(),
                            Align2::CENTER_CENTER,
                            "Selected",
                            FontId::proportional(12.0),
                            MUTED,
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
            self.query.clear();
            self.page = Page::Today;
        }
    }

    fn settings_page(&mut self, ui: &mut Ui) {
        ui.label(heading("Settings", 25.0, INK));
        ui.add_space(12.0);
        ui.label(heading("Startup", 15.0, INK));
        let mut autostart = self.dirs.autostart().exists();
        if ui
            .checkbox(&mut autostart, "Start in the tray at login")
            .changed()
            && let Err(error) = self.dirs.set_autostart(autostart)
        {
            self.message = format!("Could not change start-at-login · {error}");
        }
        ui.label(text(
            "Closing the window quits Kati Bang. Minimize to keep the countdown running.",
            13.0,
            MUTED,
        ));
        ui.add_space(16.0);
        ui.label(heading("Timetable", 15.0, INK));
        ui.label(text(
            format!("Times for {} from Amozhgary.", self.city().id),
            13.0,
            MUTED,
        ));
        let refreshing = self.refreshing.contains(&self.city().id);
        if ui
            .add_enabled(
                !refreshing,
                Button::new(if refreshing {
                    "Refreshing…"
                } else {
                    "Refresh timetable"
                }),
            )
            .clicked()
        {
            self.refresh();
        }
        if !self.message.is_empty() {
            ui.label(text(&self.message, 13.0, MUTED));
        }
        ui.hyperlink_to("Open the source timetable", &self.city().source_url);
        ui.add_space(12.0);
        ui.separator();
        ui.add_space(4.0);
        if ui.button("Quit Kati Bang").clicked() {
            self.events.send(Event::Quit);
        }
    }

    fn overview(&self, ui: &mut Ui, today: NaiveDate) {
        let day = self.city().day(today);
        let width = ui.available_width();
        let (hero, _) = ui.allocate_exact_size(vec2(width, 176.0), Sense::hover());
        let painter = ui.painter();
        painter.rect(
            hero,
            16.0,
            SURFACE,
            Stroke::new(1.0, EDGE),
            egui::StrokeKind::Inside,
        );

        let right = hero.right() - 16.0;
        let top = hero.top();
        let paint = |x, y, anchor, label: &str, size, family, color| {
            painter.text(
                pos2(x, top + y),
                anchor,
                label,
                FontId::new(size, family),
                color,
            );
        };
        paint(
            right,
            13.0,
            Align2::RIGHT_TOP,
            "کاتەکانی بانگ",
            25.0,
            bold_family(),
            INK,
        );
        paint(
            right,
            51.0,
            Align2::RIGHT_TOP,
            &self.city().name_ckb,
            17.0,
            bold_family(),
            ACCENT,
        );
        if let Some(weekday) = day.and_then(|day| day.weekday.as_deref()) {
            paint(
                right,
                72.0,
                Align2::RIGHT_TOP,
                weekday,
                13.0,
                FontFamily::Proportional,
                MUTED,
            );
        }

        let left = hero.left() + 16.0;
        paint(
            left,
            12.0,
            Align2::LEFT_TOP,
            "Next prayer",
            14.0,
            FontFamily::Proportional,
            MUTED,
        );
        if self.next.target > 0 {
            let time_width = painter
                .layout_no_wrap(
                    self.next.time.clone(),
                    FontId::new(43.0, bold_family()),
                    INK,
                )
                .size()
                .x;
            let beside = left + time_width + 16.0;
            let tomorrow = chrono::DateTime::from_timestamp(self.next.target, 0)
                .is_some_and(|target| target.with_timezone(&Baghdad).date_naive() > today);
            paint(
                left,
                38.0,
                Align2::LEFT_TOP,
                &self.next.time,
                43.0,
                bold_family(),
                INK,
            );
            paint(
                beside,
                37.0,
                Align2::LEFT_TOP,
                &self.next.prayer,
                22.0,
                bold_family(),
                ACCENT,
            );
            let left_text = if tomorrow {
                format!("Tomorrow · {} left", self.next.remaining(Utc::now()))
            } else {
                format!("{} left", self.next.remaining(Utc::now()))
            };
            paint(
                beside,
                64.0,
                Align2::LEFT_TOP,
                &left_text,
                13.0,
                FontFamily::Proportional,
                MUTED,
            );
        } else {
            paint(
                left,
                43.0,
                Align2::LEFT_TOP,
                "Next prayer unavailable",
                17.0,
                bold_family(),
                INK,
            );
        }

        let strip = Rect::from_min_max(pos2(left, top + 108.0), pos2(right, hero.bottom() - 12.0));
        painter.rect_filled(strip, 10.0, BACKGROUND);
        let cell_width = strip.width() / PRAYERS.len() as f32;
        for (index, &(id, label)) in PRAYERS.iter().rev().enumerate() {
            let cell = Rect::from_min_size(
                pos2(strip.left() + index as f32 * cell_width, strip.top()),
                vec2(cell_width, strip.height()),
            );
            let time = day
                .and_then(|day| day.times.get(id))
                .map_or_else(|| "—".into(), |time| time.format("%H:%M").to_string());
            let active = self.next.prayer == label
                && chrono::DateTime::from_timestamp(self.next.target, 0)
                    .is_some_and(|target| target.with_timezone(&Baghdad).date_naive() == today);
            if active {
                painter.rect_filled(cell.shrink(3.0), 8.0, SELECTED);
            }
            let (label_color, time_color) = if active { (ACCENT, INK) } else { (MUTED, INK) };
            painter.text(
                pos2(cell.center().x, strip.top() + 5.0),
                Align2::CENTER_TOP,
                label,
                FontId::proportional(13.0),
                label_color,
            );
            painter.text(
                pos2(cell.center().x, strip.top() + 25.0),
                Align2::CENTER_TOP,
                time,
                FontId::new(17.0, bold_family()),
                time_color,
            );
        }
    }

    fn timetable(&mut self, ui: &mut Ui, today: NaiveDate, fixed_height: Option<f32>) {
        ui.horizontal(|ui| {
            ui.label(heading("Monthly timetable", 17.0, INK));
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if ui.button(">").on_hover_text("Next month").clicked() {
                    (self.year, self.month) = month_step(self.year, self.month, 1);
                }
                let month_label = NaiveDate::from_ymd_opt(self.year, self.month, 1)
                    .map_or_else(String::new, |date| date.format("%B %Y").to_string());
                ui.label(heading(month_label, 14.0, INK));
                if ui.button("<").on_hover_text("Previous month").clicked() {
                    (self.year, self.month) = month_step(self.year, self.month, -1);
                }
                if (self.year, self.month) != (today.year(), today.month())
                    && ui.button("Today").clicked()
                {
                    (self.year, self.month) = (today.year(), today.month());
                }
            });
        });
        let days = self.city().months.iter().find(|month| {
            month
                .days
                .first()
                .is_some_and(|day| (day.date.year(), day.date.month()) == (self.year, self.month))
        });
        let Some(days) = days else {
            ui.label(text("No saved timetable for this month.", 14.0, MUTED));
            return;
        };

        let width = ui.available_width() - ui.spacing().scroll.bar_width;
        let fractions: &[f32] = if width >= 660.0 {
            &[1.0, 1.0, 1.0, 1.0, 1.1, 0.9, 2.0, 1.0]
        } else {
            &[1.0, 1.0, 1.0, 1.0, 1.1, 0.9, 1.2]
        };
        let show_hijri = fractions.len() == 8;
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
        let (header, _) = ui.allocate_exact_size(vec2(width, 29.0), Sense::hover());
        ui.painter().rect_filled(header, 8.0, EDGE);
        let mut columns: Vec<_> = PRAYERS.iter().rev().map(|(_, label)| *label).collect();
        if show_hijri {
            columns.push("بەرواری کۆچی");
        }
        columns.push("بەروار");
        for (label, x) in columns.into_iter().zip(&centers) {
            ui.painter().text(
                pos2(header.left() + x, header.center().y),
                Align2::CENTER_CENTER,
                label,
                FontId::new(14.0, bold_family()),
                INK,
            );
        }

        let has_anomaly = days.days.iter().any(|day| day.source_issue.is_some());
        let table_height = fixed_height.unwrap_or_else(|| {
            (ui.available_height() - if has_anomaly { 26.0 } else { 0.0 }).max(120.0)
        });
        let view = (self.selected, self.year, self.month);
        let mut area = ScrollArea::vertical()
            .id_salt(view)
            .max_height(table_height)
            .min_scrolled_height(table_height);
        let jump = self.scrolled_view != Some(view);
        if jump {
            let row = days
                .days
                .iter()
                .position(|day| day.date == today)
                .unwrap_or(0);
            area = area.vertical_scroll_offset((row.saturating_sub(2)) as f32 * 29.0);
        }
        area.auto_shrink([false, false])
            .show_rows(ui, 29.0, days.days.len(), |ui, range| {
                for index in range {
                    let day = &days.days[index];
                    let (row, _) = ui.allocate_exact_size(Vec2::new(width, 29.0), Sense::hover());
                    let current = day.date == today;
                    let anomaly = day.source_issue.is_some();
                    let fill = if current {
                        SELECTED
                    } else if index % 2 == 0 {
                        SURFACE
                    } else {
                        SIDEBAR
                    };
                    let ink = if current || anomaly { ACCENT } else { INK };
                    ui.painter().rect_filled(row, 0.0, fill);
                    let mut values: Vec<_> = PRAYERS
                        .iter()
                        .rev()
                        .map(|(id, _)| {
                            day.times
                                .get(*id)
                                .map_or_else(|| "—".into(), |time| time.format("%H:%M").to_string())
                        })
                        .collect();
                    if show_hijri {
                        values.push(day.hijri_date.clone());
                    }
                    let date = day.date.format("%d %b");
                    values.push(if anomaly {
                        format!("{date} *")
                    } else {
                        date.to_string()
                    });
                    let family = if current {
                        bold_family()
                    } else {
                        FontFamily::Proportional
                    };
                    for (column, (value, x)) in values.iter().zip(&centers).enumerate() {
                        let center = pos2(row.left() + x, row.center().y);
                        if show_hijri && column == PRAYERS.len() {
                            paint_hijri(ui, center, value, family.clone(), ink);
                            continue;
                        }
                        ui.painter().text(
                            center,
                            Align2::CENTER_CENTER,
                            value,
                            FontId::new(14.0, family.clone()),
                            ink,
                        );
                    }
                }
            });
        if jump {
            self.scrolled_view = Some(view);
        }
        if has_anomaly {
            ui.add_space(6.0);
            ui.label(text(
                "* The source lists times out of order on this date.",
                12.0,
                MUTED,
            ));
        }
    }
}

// Draw numeric fields independently of the Arabic month so every digit stays in order.
fn paint_hijri(ui: &Ui, center: egui::Pos2, value: &str, family: FontFamily, color: Color32) {
    let painter = ui.painter();
    let font = FontId::new(14.0, family);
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

fn title_bar(ui: &mut Ui, maximized: bool) {
    use egui::ViewportCommand;
    let (bar, _) = ui.allocate_exact_size(vec2(ui.available_width(), 40.0), Sense::hover());
    ui.painter()
        .hline(bar.x_range(), bar.bottom() - 0.5, Stroke::new(1.0, EDGE));
    let controls = [
        ("Close", ViewportCommand::Close),
        (
            if maximized { "Restore" } else { "Maximize" },
            ViewportCommand::Maximized(!maximized),
        ),
        ("Minimize", ViewportCommand::Minimized(true)),
    ];
    let hitbox = Rect::from_min_max(
        bar.min + vec2(5.0, 5.0),
        pos2(bar.right() - 113.0, bar.bottom()),
    );
    let drag = ui.interact(
        hitbox,
        ui.scope_id().with("window-drag"),
        Sense::click_and_drag(),
    );
    if drag.double_clicked() {
        ui.ctx()
            .send_viewport_cmd(ViewportCommand::Maximized(!maximized));
    } else if drag.drag_started_by(egui::PointerButton::Primary) {
        ui.ctx().send_viewport_cmd(ViewportCommand::StartDrag);
    }
    ui.painter().text(
        bar.center(),
        Align2::CENTER_CENTER,
        "Kati Bang",
        FontId::new(14.0, bold_family()),
        INK,
    );
    for (index, (label, command)) in controls.into_iter().enumerate() {
        let center = pos2(bar.right() - 21.0 - index as f32 * 31.0, bar.center().y);
        let rect = Rect::from_center_size(center, vec2(25.0, 25.0));
        let control = ui
            .interact(rect, ui.scope_id().with(label), Sense::click())
            .on_hover_text(label);
        let fill = if control.hovered() && index == 0 {
            Color32::from_rgb(143, 54, 61)
        } else if control.hovered() {
            EDGE
        } else {
            SURFACE
        };
        let painter = ui.painter();
        let stroke = Stroke::new(1.15, INK);
        painter.circle_filled(center, 12.5, fill);
        match index {
            0 => {
                painter.line_segment([center - vec2(3.5, 3.5), center + vec2(3.5, 3.5)], stroke);
                painter.line_segment([center + vec2(-3.5, 3.5), center + vec2(3.5, -3.5)], stroke);
            }
            1 => {
                let square = Rect::from_center_size(center, vec2(8.0, 8.0));
                if maximized {
                    painter.rect_stroke(
                        square.translate(vec2(2.0, -2.0)),
                        1.0,
                        stroke,
                        egui::StrokeKind::Inside,
                    );
                }
                painter.rect_filled(square, 1.0, fill);
                painter.rect_stroke(square, 1.0, stroke, egui::StrokeKind::Inside);
            }
            _ => {
                painter.line_segment([center - vec2(4.0, 0.0), center + vec2(4.0, 0.0)], stroke);
            }
        }
        if control.clicked() {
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
