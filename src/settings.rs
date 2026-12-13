use serde::{Deserialize, Serialize};
use std::{collections::BTreeMap, fs, path::Path};

#[derive(Clone, Copy, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Remaining {
    /// 10:36
    #[default]
    Clock,
    /// 10h 36m
    Words,
    /// 636 min
    Minutes,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Panel {
    pub show_icon: bool,
    pub show_city: bool,
    pub show_prayer: bool,
    pub show_time: bool,
    pub show_remaining: bool,
    pub remaining: Remaining,
    pub show_left_word: bool,
}

impl Default for Panel {
    fn default() -> Self {
        Self {
            show_icon: true,
            show_city: false,
            show_prayer: true,
            show_time: true,
            show_remaining: true,
            remaining: Remaining::Clock,
            show_left_word: true,
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Alert {
    /// Notify when the prayer time arrives.
    pub at_time: bool,
    /// Notify this many minutes before (0 = off).
    pub before: u32,
}

impl Default for Alert {
    fn default() -> Self {
        Self {
            at_time: true,
            before: 0,
        }
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Tone {
    #[default]
    Chime,
    Bell,
    /// The desktop's own notification sound.
    Desktop,
}

/// Panel settings for one monitor, used instead of the shared ones.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct ScreenPanel {
    pub visible: bool,
    pub panel: Panel,
}

impl Default for ScreenPanel {
    fn default() -> Self {
        Self {
            visible: true,
            panel: Panel::default(),
        }
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Notify {
    pub enabled: bool,
    pub sound: bool,
    pub tone: Tone,
    pub alerts: BTreeMap<String, Alert>,
}

impl Default for Notify {
    fn default() -> Self {
        let alerts = crate::schedule::PRAYERS
            .iter()
            .map(|(id, _)| {
                let alert = if *id == "sunrise" {
                    Alert {
                        at_time: false,
                        before: 0,
                    }
                } else {
                    Alert::default()
                };
                (id.to_string(), alert)
            })
            .collect();
        Self {
            enabled: true,
            sound: true,
            tone: Tone::default(),
            alerts,
        }
    }
}

impl Notify {
    pub fn alert(&self, id: &str) -> Alert {
        self.alerts.get(id).copied().unwrap_or(Alert {
            at_time: false,
            before: 0,
        })
    }
}

/// What the window shows. Every part can be hidden.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Visibility {
    pub header_date: bool,
    pub dates_card: bool,
    pub countdown: bool,
    pub seconds: bool,
    pub progress: bool,
    pub prayer_cards: bool,
    pub sunrise: bool,
    pub tomorrow: bool,
    pub sidebar_countdown: bool,
    pub hijri_column: bool,
    pub weekday_column: bool,
    pub dim_past: bool,
    pub highlight_friday: bool,
    pub city_next_prayer: bool,
}

impl Default for Visibility {
    fn default() -> Self {
        Self {
            header_date: true,
            dates_card: true,
            countdown: true,
            seconds: true,
            progress: true,
            prayer_cards: true,
            sunrise: true,
            tomorrow: true,
            sidebar_countdown: true,
            hijri_column: true,
            weekday_column: true,
            dim_past: true,
            highlight_friday: true,
            city_next_prayer: true,
        }
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Settings {
    pub twelve_hour: bool,
    /// Closing the window keeps Kati Bang running for the panel and notifications.
    pub close_to_background: bool,
    /// The icon among the system tray icons.
    pub show_tray: bool,
    /// The countdown text in the top bar or taskbar.
    pub show_panel: bool,
    /// Interface scale; `None` follows the desktop text scale.
    pub zoom: Option<f32>,
    pub panel: Panel,
    /// Per-monitor overrides, keyed by connector name.
    pub screens: BTreeMap<String, ScreenPanel>,
    pub notify: Notify,
    pub show: Visibility,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            twelve_hour: false,
            close_to_background: true,
            show_tray: true,
            show_panel: true,
            zoom: None,
            panel: Panel::default(),
            screens: BTreeMap::new(),
            notify: Notify::default(),
            show: Visibility::default(),
        }
    }
}

impl Settings {
    pub fn load(path: &Path) -> Self {
        fs::read(path)
            .ok()
            .and_then(|bytes| serde_json::from_slice(&bytes).ok())
            .unwrap_or_default()
    }

    pub fn save(&self, path: &Path) -> std::io::Result<()> {
        if let Some(parent) = path.parent() {
            fs::create_dir_all(parent)?;
        }
        let temporary = path.with_extension("tmp");
        fs::write(&temporary, serde_json::to_vec_pretty(self)?)?;
        fs::rename(temporary, path)
    }
}

pub fn remaining_text(seconds: i64, style: Remaining) -> String {
    let minutes = (seconds.max(0) + 59) / 60;
    match style {
        Remaining::Clock => format!("{}:{:02}", minutes / 60, minutes % 60),
        Remaining::Words if minutes >= 60 => format!("{}h {}m", minutes / 60, minutes % 60),
        Remaining::Words => format!("{minutes}m"),
        Remaining::Minutes => format!("{minutes} min"),
    }
}

/// Desktop text scaling (GNOME "Large text" / text-scaling-factor).
pub fn system_text_scale() -> f32 {
    std::process::Command::new("gsettings")
        .args(["get", "org.gnome.desktop.interface", "text-scaling-factor"])
        .output()
        .ok()
        .and_then(|output| String::from_utf8(output.stdout).ok())
        .and_then(|value| value.trim().parse::<f32>().ok())
        .filter(|value| (0.5..=3.0).contains(value))
        .unwrap_or(1.0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn remaining_styles() {
        let s = 10 * 3600 + 36 * 60;
        assert_eq!(remaining_text(s, Remaining::Clock), "10:36");
        assert_eq!(remaining_text(s, Remaining::Words), "10h 36m");
        assert_eq!(remaining_text(s, Remaining::Minutes), "636 min");
        assert_eq!(remaining_text(5 * 60, Remaining::Clock), "0:05");
    }
}
