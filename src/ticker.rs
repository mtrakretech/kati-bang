//! Runs every second on its own thread, so the panel text and prayer notifications keep
//! working while the window is hidden (a hidden Wayland window gets no frames).

use crate::{
    schedule::{City, PRAYERS, ScreenStatus, Status},
    settings::{Panel, Settings, Tone, remaining_text},
};
use chrono::{DateTime, TimeZone, Utc};
use chrono_tz::Tz;
use std::{
    collections::{HashMap, HashSet},
    sync::{Arc, Mutex},
    time::Duration,
};
use zbus::{blocking::Connection, zvariant::Value};

#[derive(Clone)]
pub struct Upcoming {
    pub id: &'static str,
    pub label: &'static str,
    pub target: i64,
    /// Published 12-hour value, when the source has one.
    pub source_time: Option<String>,
}

pub struct Shared {
    pub settings: Settings,
    pub city: String,
    pub city_id: String,
    pub tz: Tz,
    pub upcoming: Vec<Upcoming>,
}

/// The next week of prayer times for a city.
pub fn upcoming(city: &City, now: DateTime<Utc>) -> Vec<Upcoming> {
    let tz = city.tz();
    let today = now.with_timezone(&tz).date_naive();
    let mut list = Vec::new();
    for date in today.iter_days().take(7) {
        let Some(day) = city.day(date) else { continue };
        if day.source_issue.is_some() {
            continue;
        }
        for (id, label) in PRAYERS {
            let Some(time) = day.times.get(id) else {
                continue;
            };
            let Some(target) = tz.from_local_datetime(&date.and_time(*time)).single() else {
                continue;
            };
            list.push(Upcoming {
                id,
                label,
                target: target.timestamp(),
                source_time: day.source_times.get(id).cloned(),
            });
        }
    }
    list
}

pub fn english(id: &str) -> &'static str {
    match id {
        "fajr" => "Fajr",
        "sunrise" => "Sunrise",
        "dhuhr" => "Dhuhr",
        "asr" => "Asr",
        "maghrib" => "Maghrib",
        "isha" => "Isha",
        _ => "Prayer",
    }
}

pub fn clock(target: i64, tz: Tz, twelve: bool, source: Option<&str>) -> String {
    let local = DateTime::from_timestamp(target, 0)
        .unwrap_or_default()
        .with_timezone(&tz);
    if twelve {
        let suffix = local.format("%p").to_string();
        let value = source
            .map(str::to_owned)
            .unwrap_or_else(|| local.format("%I:%M").to_string());
        format!("{value} {suffix}")
    } else {
        local.format("%H:%M").to_string()
    }
}

/// Panel label and menu detail for the next prayer.
pub fn status(shared: &Shared, now: i64) -> Status {
    let Some(next) = shared
        .upcoming
        .iter()
        .find(|item| item.id != "sunrise" && item.target > now)
    else {
        return Status {
            city: shared.city.clone(),
            panel: "Kati Bang · —".into(),
            detail: format!("{}: no upcoming time", shared.city_id),
            show_icon: true,
            visible: shared.settings.show_panel,
            ..Status::default()
        };
    };
    let settings = &shared.settings;
    let time = clock(
        next.target,
        shared.tz,
        settings.twelve_hour,
        next.source_time.as_deref(),
    );
    let label =
        |panel: &Panel| panel_text(panel, &shared.city, next.label, &time, next.target - now);
    let screens = settings
        .screens
        .iter()
        .map(|(connector, screen)| {
            let status = ScreenStatus {
                panel: label(&screen.panel),
                show_icon: screen.panel.show_icon,
                visible: settings.show_panel && screen.visible,
            };
            (connector.clone(), status)
        })
        .collect();
    Status {
        city: shared.city.clone(),
        prayer: next.label.into(),
        time: time.clone(),
        target: next.target,
        panel: label(&settings.panel),
        screens,
        detail: format!(
            "{} · {} at {time} · {} left",
            shared.city_id,
            english(next.id),
            remaining_text(next.target - now, crate::settings::Remaining::Words)
        ),
        show_icon: settings.panel.show_icon,
        visible: settings.show_panel,
    }
}

fn panel_text(panel: &Panel, city: &str, prayer: &str, time: &str, seconds: i64) -> String {
    let remaining = remaining_text(seconds, panel.remaining);
    // Built left-to-right; the Kurdish words are isolated so they keep their own order.
    let mut parts = Vec::new();
    if panel.show_city {
        parts.push(format!("\u{2068}{city}\u{2069}"));
    }
    if panel.show_prayer {
        parts.push(format!("\u{2068}{prayer}\u{2069}"));
    }
    if panel.show_time {
        parts.push(time.to_string());
    }
    let mut text = parts.join(" ");
    if panel.show_remaining {
        let left = if panel.show_left_word {
            format!("{remaining} left")
        } else {
            remaining
        };
        text = if text.is_empty() {
            left
        } else {
            format!("{text} · {left}")
        };
    }
    format!("\u{200E}{text}")
}

pub fn notify(connection: &Connection, summary: &str, body: &str, sound: Option<Tone>) {
    let mut hints: HashMap<&str, Value> = HashMap::new();
    hints.insert("urgency", Value::U8(1));
    hints.insert("desktop-entry", Value::from(crate::APP_ID));
    match sound {
        Some(tone) if !crate::sound::play(tone) => {
            hints.insert("sound-name", Value::from("complete"));
        }
        // Silent, or we played our own sound.
        _ => {
            hints.insert("suppress-sound", Value::Bool(true));
        }
    }
    let result = connection.call_method(
        Some("org.freedesktop.Notifications"),
        "/org/freedesktop/Notifications",
        Some("org.freedesktop.Notifications"),
        "Notify",
        &(
            "Kati Bang",
            0u32,
            crate::APP_ID,
            summary,
            body,
            Vec::<&str>::new(),
            hints,
            -1i32,
        ),
    );
    if let Err(error) = result {
        eprintln!("Could not show notification: {error}");
    }
}

pub fn spawn(shared: Arc<Mutex<Shared>>, status: Arc<Mutex<Status>>) {
    std::thread::spawn(move || {
        let connection = Connection::session().ok();
        let log = crate::Dirs::new().cache.join("notified");
        let mut fired: HashSet<(i64, String, u32)> = std::fs::read(&log)
            .ok()
            .and_then(|bytes| serde_json::from_slice(&bytes).ok())
            .unwrap_or_default();
        loop {
            let now = Utc::now().timestamp();
            let mut alerts = Vec::new();
            {
                let shared = shared.lock().unwrap();
                *status.lock().unwrap() = self::status(&shared, now);
                let notify = &shared.settings.notify;
                if notify.enabled {
                    for item in &shared.upcoming {
                        let alert = notify.alert(item.id);
                        let mut offsets = Vec::new();
                        if alert.at_time {
                            offsets.push(0);
                        }
                        if alert.before > 0 {
                            offsets.push(alert.before);
                        }
                        for before in offsets {
                            let at = item.target - before as i64 * 60;
                            // Fire within two minutes of the moment, once.
                            if now >= at
                                && now < at + 120
                                && fired.insert((item.target, item.id.to_string(), before))
                            {
                                let time = clock(
                                    item.target,
                                    shared.tz,
                                    shared.settings.twelve_hour,
                                    item.source_time.as_deref(),
                                );
                                let summary = format!("{} · {time}", item.label);
                                let body = if before == 0 {
                                    format!(
                                        "It is time for {} in {}.",
                                        english(item.id),
                                        shared.city_id
                                    )
                                } else {
                                    format!(
                                        "{} in {before} minutes in {}.",
                                        english(item.id),
                                        shared.city_id
                                    )
                                };
                                alerts.push((summary, body, notify.sound.then_some(notify.tone)));
                            }
                        }
                    }
                }
            }
            fired.retain(|(target, _, _)| *target > now - 3600);
            if !alerts.is_empty()
                && let Ok(bytes) = serde_json::to_vec(&fired)
            {
                let _ = std::fs::write(&log, bytes);
            }
            if let Some(connection) = &connection {
                for (summary, body, sound) in alerts {
                    notify(connection, &summary, &body, sound);
                }
            }
            std::thread::sleep(Duration::from_millis(1000));
        }
    });
}
