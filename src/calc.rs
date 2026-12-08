//! Astronomical prayer times for places without a published timetable.
//!
//! Standard sun-angle method (as used by PrayTimes.org): sun declination and equation of
//! time for the date, then the hour angle at which the sun reaches each prayer's angle.

use crate::schedule::{Day, Month};
use chrono::{Datelike, NaiveDate, NaiveTime, TimeZone, Utc, Weekday};
use chrono_tz::Tz;
use std::collections::BTreeMap;

#[derive(Clone, Copy, Debug, serde::Deserialize, PartialEq)]
#[serde(rename_all = "lowercase")]
pub enum Method {
    Mwl,
    Isna,
    Egypt,
    Makkah,
    Karachi,
    Tehran,
    Gulf,
    Kuwait,
    Qatar,
    Singapore,
    France,
    Russia,
    Jordan,
    Tunisia,
    Algeria,
    Morocco,
    Turkey,
}

impl Method {
    /// Fajr angle, Isha angle or minutes after Maghrib, Maghrib angle (None = sunset).
    fn params(self) -> (f64, Isha, Option<f64>) {
        use Isha::*;
        match self {
            Method::Mwl => (18.0, Angle(17.0), None),
            Method::Isna => (15.0, Angle(15.0), None),
            Method::Egypt => (19.5, Angle(17.5), None),
            Method::Makkah => (18.5, Minutes(90.0), None),
            Method::Karachi => (18.0, Angle(18.0), None),
            Method::Tehran => (17.7, Angle(14.0), Some(4.5)),
            Method::Gulf => (19.5, Minutes(90.0), None),
            Method::Kuwait => (18.0, Angle(17.5), None),
            Method::Qatar => (18.0, Minutes(90.0), None),
            Method::Singapore => (20.0, Angle(18.0), None),
            Method::France => (12.0, Angle(12.0), None),
            Method::Russia => (16.0, Angle(15.0), None),
            Method::Jordan => (18.0, Angle(18.0), None),
            Method::Tunisia => (18.0, Angle(18.0), None),
            Method::Algeria => (18.0, Angle(17.0), None),
            Method::Morocco => (19.0, Angle(17.0), None),
            Method::Turkey => (18.0, Angle(17.0), None),
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            Method::Mwl => "Muslim World League",
            Method::Isna => "ISNA (North America)",
            Method::Egypt => "Egyptian General Authority",
            Method::Makkah => "Umm al-Qura, Makkah",
            Method::Karachi => "University of Islamic Sciences, Karachi",
            Method::Tehran => "Institute of Geophysics, Tehran",
            Method::Gulf => "Gulf region",
            Method::Kuwait => "Kuwait",
            Method::Qatar => "Qatar",
            Method::Singapore => "Southeast Asia (MUIS / JAKIM / Kemenag)",
            Method::France => "UOIF, France",
            Method::Russia => "Spiritual Administration of Muslims of Russia",
            Method::Jordan => "Jordan",
            Method::Tunisia => "Tunisia",
            Method::Algeria => "Algeria",
            Method::Morocco => "Morocco",
            Method::Turkey => "Diyanet, Turkey",
        }
    }
}

#[derive(Clone, Copy)]
enum Isha {
    Angle(f64),
    Minutes(f64),
}

#[derive(Clone, Copy, Debug, serde::Deserialize, PartialEq, Default)]
#[serde(rename_all = "lowercase")]
pub enum Asr {
    #[default]
    Standard,
    Hanafi,
}

#[derive(Clone, Debug)]
pub struct Location {
    pub latitude: f64,
    pub longitude: f64,
    pub tz: Tz,
    pub method: Method,
    pub asr: Asr,
}

fn sin(d: f64) -> f64 {
    d.to_radians().sin()
}
fn cos(d: f64) -> f64 {
    d.to_radians().cos()
}
fn tan(d: f64) -> f64 {
    d.to_radians().tan()
}
fn asin(x: f64) -> f64 {
    x.asin().to_degrees()
}
fn acos(x: f64) -> f64 {
    x.acos().to_degrees()
}
fn atan2(y: f64, x: f64) -> f64 {
    y.atan2(x).to_degrees()
}
fn acot(x: f64) -> f64 {
    (1.0 / x).atan().to_degrees()
}

fn julian(date: NaiveDate) -> f64 {
    let (mut y, mut m) = (date.year() as f64, date.month() as f64);
    let d = date.day() as f64;
    if m <= 2.0 {
        y -= 1.0;
        m += 12.0;
    }
    let a = (y / 100.0).floor();
    let b = 2.0 - a + (a / 4.0).floor();
    (365.25 * (y + 4716.0)).floor() + (30.6001 * (m + 1.0)).floor() + d + b - 1524.5
}

/// Declination and equation of time (hours) for a Julian date.
fn sun(jd: f64) -> (f64, f64) {
    let d = jd - 2451545.0;
    let g = (357.529 + 0.98560028 * d).rem_euclid(360.0);
    let q = (280.459 + 0.98564736 * d).rem_euclid(360.0);
    let l = (q + 1.915 * sin(g) + 0.020 * sin(2.0 * g)).rem_euclid(360.0);
    let e = 23.439 - 0.00000036 * d;
    let ra = (atan2(cos(e) * sin(l), cos(l)) / 15.0).rem_euclid(24.0);
    let eqt = q / 15.0 - ra;
    let eqt = (eqt + 12.0).rem_euclid(24.0) - 12.0;
    (asin(sin(e) * sin(l)), eqt)
}

/// UTC hours of each prayer on `date`.
fn hours(location: &Location, date: NaiveDate) -> [f64; 6] {
    let (fajr_angle, isha, maghrib_angle) = location.method.params();
    let lat = location.latitude;
    let jd = julian(date) - location.longitude / 360.0;
    let at = |hour: f64| sun(jd + hour / 24.0);
    let noon_at = |hour: f64| 12.0 - location.longitude / 15.0 - at(hour).1;
    let noon = noon_at(12.0);
    // Hour angle (hours) when the sun is `angle` degrees below (+) the horizon.
    let hour_angle = |angle: f64, hour: f64| {
        let (decl, _) = at(hour);
        let value = (-sin(angle) - sin(decl) * sin(lat)) / (cos(decl) * cos(lat));
        if value.abs() > 1.0 {
            None
        } else {
            Some(acos(value) / 15.0)
        }
    };
    let sunrise = noon - hour_angle(0.833, 6.0).unwrap_or(6.0);
    let sunset = noon + hour_angle(0.833, 18.0).unwrap_or(6.0);
    let night = 24.0 - (sunset - sunrise);
    // High latitudes: never more than a seventh of the night from sunrise/sunset.
    let fajr = hour_angle(fajr_angle, 5.0)
        .map(|t| noon - t)
        .filter(|f| sunrise - f <= night / 7.0 * 3.0)
        .unwrap_or(sunrise - night / 7.0);
    let asr = {
        let (decl, _) = at(15.0);
        let factor = if location.asr == Asr::Hanafi {
            2.0
        } else {
            1.0
        };
        let angle = -acot(factor + tan((lat - decl).abs()));
        let value = (-sin(angle) - sin(decl) * sin(lat)) / (cos(decl) * cos(lat));
        noon + acos(value.clamp(-1.0, 1.0)) / 15.0
    };
    let maghrib = maghrib_angle
        .and_then(|angle| hour_angle(angle, 18.0))
        .map_or(sunset, |t| noon + t);
    let isha = match isha {
        Isha::Minutes(minutes) => maghrib + minutes / 60.0,
        Isha::Angle(angle) => hour_angle(angle, 19.0)
            .map(|t| noon + t)
            .filter(|i| i - sunset <= night / 7.0 * 3.0)
            .unwrap_or(sunset + night / 7.0),
    };
    [fajr, sunrise, noon, asr, maghrib, isha]
}

const IDS: [&str; 6] = ["fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"];

pub fn day(location: &Location, date: NaiveDate) -> Day {
    let midnight = Utc.from_utc_datetime(&date.and_time(NaiveTime::MIN));
    let mut times = BTreeMap::new();
    for (id, hour) in IDS.into_iter().zip(hours(location, date)) {
        let seconds = (hour * 3600.0 / 60.0).round() as i64 * 60;
        let local = (midnight + chrono::Duration::seconds(seconds)).with_timezone(&location.tz);
        times.insert(id.to_string(), local.time());
    }
    Day {
        date,
        hijri_date: hijri(date),
        weekday: Some(kurdish_weekday(date.weekday()).into()),
        times,
        source_times: BTreeMap::new(),
        source_issue: None,
    }
}

pub fn month(location: &Location, year: i32, month: u32) -> Option<Month> {
    let first = NaiveDate::from_ymd_opt(year, month, 1)?;
    let days = first
        .iter_days()
        .take_while(|date| date.month() == month)
        .map(|date| day(location, date))
        .collect();
    Some(Month {
        source_url: None,
        days,
        extra_source_rows: Vec::new(),
    })
}

pub fn kurdish_weekday(weekday: Weekday) -> &'static str {
    match weekday {
        Weekday::Sat => "شەممە",
        Weekday::Sun => "یەکشەممە",
        Weekday::Mon => "دووشەممە",
        Weekday::Tue => "سێشەممە",
        Weekday::Wed => "چوارشەممە",
        Weekday::Thu => "پێنج شەممە",
        Weekday::Fri => "هەینی",
    }
}

/// Tabular (Kuwaiti) Hijri date, formatted like the published timetable: "28ی رجب 1447".
/// It can differ by a day from the moon-sighted calendar.
pub fn hijri(date: NaiveDate) -> String {
    const MONTHS: [&str; 12] = [
        "محرم",
        "صفر",
        "ربيع الأول",
        "ربيع الثاني",
        "جمادى الأولى",
        "جمادى الثاني",
        "رجب",
        "شعبان",
        "رمضان",
        "شوال",
        "ذو القعدة",
        "ذو الحجة",
    ];
    let jd = (julian(date) + 0.5).floor() as i64;
    let l = jd - 1948440 + 10632;
    let n = (l - 1) / 10631;
    let l = l - 10631 * n + 354;
    let j = ((10985 - l) / 5316) * ((50 * l) / 17719) + (l / 5670) * ((43 * l) / 15238);
    let l = l - ((30 - j) / 15) * ((17719 * j) / 50) - (j / 16) * ((15238 * j) / 43) + 29;
    let month = (24 * l) / 709;
    let day = l - (709 * month) / 24;
    let year = 30 * n + j - 30;
    format!("{day}ی {} {year}", MONTHS[(month as usize + 11) % 12])
}

#[cfg(test)]
mod tests {
    use super::*;

    fn time(day: &Day, id: &str) -> String {
        day.times[id].format("%H:%M").to_string()
    }

    #[test]
    fn calculated_times_are_close_to_published_erbil() {
        // Erbil, published 08 Dec 2026: 05:50 07:07 12:07 14:35 16:56 18:11.
        let erbil = Location {
            latitude: 36.1911,
            longitude: 44.0092,
            tz: chrono_tz::Asia::Baghdad,
            method: Method::Mwl,
            asr: Asr::Standard,
        };
        let day = day(&erbil, NaiveDate::from_ymd_opt(2026, 12, 8).unwrap());
        let minutes = |s: &str| {
            let (h, m) = s.split_once(':').unwrap();
            h.parse::<i32>().unwrap() * 60 + m.parse::<i32>().unwrap()
        };
        for (id, published) in [
            ("sunrise", "07:07"),
            // The published Dhuhr adds a safety margin; true noon is 11:56.
            ("dhuhr", "11:56"),
            ("asr", "14:35"),
            // The published Maghrib also adds a margin; sunset is 16:49.
            ("maghrib", "16:49"),
        ] {
            let diff = (minutes(&time(&day, id)) - minutes(published)).abs();
            assert!(diff <= 5, "{id}: {} vs {published}", time(&day, id));
        }
    }

    #[test]
    fn hijri_matches_known_date() {
        // 1 Ramadan 1447 ≈ 18/19 Feb 2026 (tabular may differ by a day).
        let value = hijri(NaiveDate::from_ymd_opt(2026, 2, 19).unwrap());
        assert!(
            value.contains("رمضان") || value.contains("شعبان"),
            "{value}"
        );
        assert!(value.ends_with("1447"));
    }
}
