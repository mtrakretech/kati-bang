use crate::calc::{self, Asr, Location, Method};
use chrono::{DateTime, Datelike, NaiveDate, NaiveTime, TimeZone, Utc};
use chrono_tz::{Asia::Baghdad, Tz};
use serde::{Deserialize, Serialize};
use std::{collections::BTreeMap, fs, path::Path, process::Command};

pub const PRAYERS: [(&str, &str); 6] = [
    ("fajr", "بەیانی"),
    ("sunrise", "خۆرهەڵاتن"),
    ("dhuhr", "نیوەڕۆ"),
    ("asr", "عەسر"),
    ("maghrib", "مەغریب"),
    ("isha", "عیشاء"),
];

#[derive(Deserialize)]
pub struct Schedule {
    #[serde(default)]
    pub retrieved_at: Option<String>,
    pub cities: Vec<City>,
}

#[derive(Deserialize)]
pub struct City {
    pub id: String,
    pub name_ckb: String,
    pub source_url: String,
    pub months: Vec<Month>,
    /// When this city's data was fetched (from the bundle or the refresh cache).
    #[serde(skip)]
    pub retrieved_at: Option<String>,
    #[serde(skip, default = "iraq")]
    pub country: String,
    #[serde(skip, default = "iraq_ckb")]
    pub country_ckb: String,
    /// Set for cities whose times are calculated rather than published.
    #[serde(skip)]
    pub location: Option<Location>,
}

fn iraq() -> String {
    "Iraq".into()
}

fn iraq_ckb() -> String {
    "عێراق".into()
}

#[derive(Deserialize)]
struct WorldCountry {
    country: String,
    country_ckb: String,
    method: Method,
    #[serde(default)]
    asr: Asr,
    cities: Vec<WorldCity>,
}

#[derive(Deserialize)]
struct WorldCity {
    id: String,
    name_ckb: String,
    lat: f64,
    lon: f64,
    tz: Tz,
}

#[derive(Clone, Deserialize)]
pub struct Month {
    #[serde(default)]
    pub source_url: Option<String>,
    pub days: Vec<Day>,
    #[serde(default)]
    pub extra_source_rows: Vec<ExtraRow>,
}

/// A source row whose date does not exist (for example 30 February).
#[derive(Clone, Deserialize)]
pub struct ExtraRow {
    pub source_date: String,
}

#[derive(Clone, Deserialize)]
pub struct Day {
    pub date: NaiveDate,
    #[serde(default)]
    pub source_times: BTreeMap<String, String>,
    pub hijri_date: String,
    pub weekday: Option<String>,
    pub times: BTreeMap<String, NaiveTime>,
    pub source_issue: Option<String>,
}

#[derive(Clone, Default, Serialize)]
pub struct Status {
    pub city: String,
    pub prayer: String,
    pub time: String,
    pub target: i64,
    /// Ready-made panel label, following the user's panel settings.
    pub panel: String,
    /// Longer description for the panel menu and tray.
    pub detail: String,
    pub show_icon: bool,
    pub visible: bool,
    /// Per-monitor labels for monitors with their own settings.
    pub screens: BTreeMap<String, ScreenStatus>,
}

#[derive(Clone, Default, Serialize)]
pub struct ScreenStatus {
    pub panel: String,
    pub show_icon: bool,
    pub visible: bool,
}

impl Status {
    #[cfg(test)]
    pub fn minutes(&self, now: DateTime<Utc>) -> i64 {
        ((self.target - now.timestamp()).max(0) + 59) / 60
    }

    #[cfg(test)]
    pub fn remaining(&self, now: DateTime<Utc>) -> String {
        let minutes = self.minutes(now);
        if minutes >= 60 {
            format!("{}h {}m", minutes / 60, minutes % 60)
        } else {
            format!("{minutes}m")
        }
    }
}

impl Schedule {
    pub fn bundled() -> serde_json::Result<Self> {
        let mut schedule: Self = serde_json::from_str(include_str!("../data/prayer-times.json"))?;
        for city in &mut schedule.cities {
            city.retrieved_at = schedule.retrieved_at.clone();
        }
        let world: Vec<WorldCountry> =
            serde_json::from_str(include_str!("../data/world-cities.json"))?;
        let today = Utc::now().date_naive();
        for country in world {
            for place in country.cities {
                let mut city = City {
                    id: place.id,
                    name_ckb: place.name_ckb,
                    source_url: String::new(),
                    months: Vec::new(),
                    retrieved_at: None,
                    country: country.country.clone(),
                    country_ckb: country.country_ckb.clone(),
                    location: Some(Location {
                        latitude: place.lat,
                        longitude: place.lon,
                        tz: place.tz,
                        method: country.method,
                        asr: country.asr,
                    }),
                };
                // Enough for today's countdown; other months are made on demand.
                for step in [-1, 0, 1] {
                    let index = today.year() * 12 + today.month0() as i32 + step;
                    city.ensure_month(index.div_euclid(12), index.rem_euclid(12) as u32 + 1);
                }
                schedule.cities.push(city);
            }
        }
        Ok(schedule)
    }

    /// Index of a city by ID or Sorani name.
    pub fn find(&self, value: &str) -> Option<usize> {
        self.cities
            .iter()
            .position(|city| city.id.eq_ignore_ascii_case(value) || city.name_ckb == value)
    }

    pub fn countries(&self) -> Vec<(String, String)> {
        let mut seen = Vec::<(String, String)>::new();
        for city in &self.cities {
            if !seen.iter().any(|(name, _)| *name == city.country) {
                seen.push((city.country.clone(), city.country_ckb.clone()));
            }
        }
        seen
    }
}

impl City {
    pub fn tz(&self) -> Tz {
        self.location
            .as_ref()
            .map_or(Baghdad, |location| location.tz)
    }

    pub fn calculated(&self) -> bool {
        self.location.is_some()
    }

    /// Calculate a month for a city without a published timetable.
    pub fn ensure_month(&mut self, year: i32, month: u32) {
        let Some(location) = &self.location else {
            return;
        };
        let exists = self.months.iter().any(|m| {
            m.days
                .first()
                .is_some_and(|d| (d.date.year(), d.date.month()) == (year, month))
        });
        if !exists && let Some(generated) = calc::month(location, year, month) {
            self.months.push(generated);
            self.months.sort_by_key(|m| m.days.first().map(|d| d.date));
        }
    }

    /// Make sure the days around `today` exist, so the countdown never stops.
    ///
    /// Published timetables follow the solar year, so when a new year has not been
    /// downloaded yet the same month of the latest saved year is used until a refresh.
    pub fn ensure_ahead(&mut self, today: NaiveDate) {
        let around = [-1, 0, 7].map(|offset| today + chrono::Duration::days(offset));
        for date in around {
            let (year, month) = (date.year(), date.month());
            if self.calculated() {
                self.ensure_month(year, month);
            } else if self.day(date).is_none() {
                self.borrow_month(year, month);
            }
        }
    }

    fn borrow_month(&mut self, year: i32, month: u32) {
        let Some(source) = self
            .months
            .iter()
            .filter(|m| {
                m.days
                    .first()
                    .is_some_and(|d| d.date.month() == month && d.date.year() < year)
            })
            .max_by_key(|m| m.days.first().map(|d| d.date))
        else {
            return;
        };
        let Some(first) = NaiveDate::from_ymd_opt(year, month, 1) else {
            return;
        };
        let days = first
            .iter_days()
            .take_while(|date| date.month() == month)
            .filter_map(|date| {
                // 29 February borrows the 28th.
                let template = source
                    .days
                    .iter()
                    .find(|d| d.date.day() == date.day())
                    .or_else(|| source.days.last())?;
                Some(Day {
                    date,
                    hijri_date: calc::hijri(date),
                    weekday: Some(calc::kurdish_weekday(date.weekday()).into()),
                    ..template.clone()
                })
            })
            .collect();
        self.months.push(Month {
            source_url: None,
            days,
            extra_source_rows: Vec::new(),
        });
        self.months.sort_by_key(|m| m.days.first().map(|d| d.date));
    }

    pub fn day(&self, date: NaiveDate) -> Option<&Day> {
        self.months
            .iter()
            .flat_map(|month| &month.days)
            .find(|day| day.date == date)
    }

    pub fn merge(&mut self, newer: City) {
        if newer.retrieved_at.is_some() {
            self.retrieved_at = newer.retrieved_at;
        }
        for month in newer.months {
            if let Some(first) = month.days.first() {
                self.months.retain(|old| {
                    old.days.first().is_none_or(|day| {
                        (day.date.year(), day.date.month())
                            != (first.date.year(), first.date.month())
                    })
                });
                self.months.push(month);
            }
        }
    }

    pub fn next(&self, now: DateTime<Utc>) -> Status {
        let tz = self.tz();
        let today = now.with_timezone(&tz).date_naive();
        for date in [Some(today), today.succ_opt()].into_iter().flatten() {
            let Some(day) = self.day(date) else { break };
            if day.source_issue.is_some() {
                break;
            }
            for (id, label) in PRAYERS.into_iter().filter(|(id, _)| *id != "sunrise") {
                let Some(&time) = day.times.get(id) else {
                    continue;
                };
                let Some(target) = tz.from_local_datetime(&date.and_time(time)).single() else {
                    continue;
                };
                if target > now {
                    return Status {
                        city: self.name_ckb.clone(),
                        prayer: label.into(),
                        time: time.format("%H:%M").to_string(),
                        target: target.timestamp(),
                        ..Status::default()
                    };
                }
            }
        }
        Status {
            city: self.name_ckb.clone(),
            ..Status::default()
        }
    }
}

pub fn load_city(path: &Path) -> Option<City> {
    let schedule = serde_json::from_slice::<Schedule>(&fs::read(path).ok()?).ok()?;
    let mut city = schedule.cities.into_iter().next()?;
    city.retrieved_at = schedule.retrieved_at;
    Some(city)
}

pub fn refresh(id: &str, date: NaiveDate, path: &Path) -> Result<City, String> {
    let executable = std::env::current_exe().map_err(|error| error.to_string())?;
    let installed = executable
        .parent()
        .and_then(Path::parent)
        .map(|prefix| prefix.join("share/kati-bang/scrape_prayer_times.py"));
    let scraper = installed.filter(|path| path.is_file()).unwrap_or_else(|| {
        Path::new(env!("CARGO_MANIFEST_DIR")).join("scripts/scrape_prayer_times.py")
    });
    let month = date.month();
    let next_month = month % 12 + 1;
    let output = Command::new("python3")
        .arg(scraper)
        .args([
            "--city",
            id,
            "--month",
            &month.to_string(),
            "--month",
            &next_month.to_string(),
            "--output",
        ])
        .arg(path)
        .output()
        .map_err(|error| error.to_string())?;
    if !output.status.success() {
        return Err(String::from_utf8_lossy(&output.stderr).trim().to_string());
    }
    load_city(path).ok_or_else(|| "The refreshed timetable could not be read.".into())
}

#[derive(Deserialize)]
struct IpLocation {
    city: Option<String>,
}

pub fn detect_city() -> Option<String> {
    let output = Command::new("curl")
        .args(["-fsS", "--max-time", "8", "https://ipinfo.io/json"])
        .output()
        .ok()?;
    if !output.status.success() {
        return None;
    }
    let location: IpLocation = serde_json::from_slice(&output.stdout).ok()?;
    let city = location.city?;
    Some(match city.to_lowercase().as_str() {
        "arbil" | "irbil" | "hewlêr" | "hawler" | "أربيل" => "Erbil".into(),
        "sulaymaniya" | "sulaimani" | "sulaymānīyah" | "as sulaymānīyah" => {
            "Sulaymaniyah".into()
        }
        "aqrah" | "aqra" | "akra" | "‘aqrah" | "عقرة" => "Akre".into(),
        "duhok" | "dohuk" | "duhūk" => "Duhok".into(),
        "basra" | "al baṣrah" => "Basrah".into(),
        "kerkuk" | "karkūk" => "Kirkuk".into(),
        _ => city,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn at(value: &str) -> DateTime<Utc> {
        DateTime::parse_from_rfc3339(value).unwrap().to_utc()
    }

    #[test]
    fn countdown_carries_minutes_into_hours() {
        let now = at("2026-12-08T14:08:00+03:00");
        for (minutes, expected) in [(0, "0m"), (59, "59m"), (60, "1h 0m"), (90, "1h 30m")] {
            let status = Status {
                target: now.timestamp() + minutes * 60,
                ..Status::default()
            };
            assert_eq!(status.remaining(now), expected);
        }
    }

    #[test]
    fn erbil_countdown_uses_baghdad_time_and_skips_sunrise() {
        let schedule = Schedule::bundled().unwrap();
        let erbil = schedule
            .cities
            .iter()
            .find(|city| city.id == "Erbil")
            .unwrap();
        let now = at("2026-12-08T14:08:00+03:00");
        let next = erbil.next(now);
        assert_eq!(
            (&*next.prayer, &*next.time, next.minutes(now)),
            ("عەسر", "14:35", 27)
        );
        assert_eq!(erbil.next(at("2026-12-08T06:00:00+03:00")).prayer, "نیوەڕۆ");
        assert_eq!(erbil.next(at("2026-12-08T18:11:00+03:00")).prayer, "بەیانی");
        assert_eq!(erbil.next(at("2026-12-31T23:59:00+03:00")).target, 0);
    }

    #[test]
    fn countdown_continues_into_an_unpublished_year() {
        let mut schedule = Schedule::bundled().unwrap();
        let index = schedule.find("erbil").unwrap();
        let erbil = &mut schedule.cities[index];
        erbil.ensure_ahead(NaiveDate::from_ymd_opt(2026, 12, 31).unwrap());
        let next = erbil.next(at("2026-12-31T23:59:00+03:00"));
        assert_eq!(next.prayer, "بەیانی");
        assert!(next.target > 0);
    }

    #[test]
    fn source_anomalies_are_not_counted_down() {
        let schedule = Schedule::bundled().unwrap();
        let halabja = schedule
            .cities
            .iter()
            .find(|city| city.id == "Halabja")
            .unwrap();
        assert_eq!(halabja.next(at("2026-09-03T12:00:00+03:00")).target, 0);
    }
}
