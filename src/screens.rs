//! The monitors GNOME currently has, so each one can have its own panel settings.

use std::collections::HashMap;
use zbus::{blocking::Connection, zvariant::OwnedValue};

#[derive(Clone)]
pub struct Screen {
    /// Connector name such as `DP-2`; stable for a given port.
    pub connector: String,
    pub name: String,
    pub primary: bool,
}

type Props = HashMap<String, OwnedValue>;
type Id = (String, String, String, String);
type Mode = (String, i32, i32, f64, f64, Vec<f64>, Props);
type Logical = (i32, i32, f64, u32, bool, Vec<Id>, Props);
type State = (u32, Vec<(Id, Vec<Mode>, Props)>, Vec<Logical>, Props);

/// Empty when not running under GNOME.
pub fn list() -> Vec<Screen> {
    query().unwrap_or_default()
}

fn query() -> zbus::Result<Vec<Screen>> {
    let reply = Connection::session()?.call_method(
        Some("org.gnome.Mutter.DisplayConfig"),
        "/org/gnome/Mutter/DisplayConfig",
        Some("org.gnome.Mutter.DisplayConfig"),
        "GetCurrentState",
        &(),
    )?;
    let (_, monitors, logical, _): State = reply.body().deserialize()?;
    Ok(monitors
        .into_iter()
        .map(|((connector, vendor, product, _), ..)| Screen {
            primary: logical
                .iter()
                .any(|l| l.4 && l.5.iter().any(|id| id.0 == connector)),
            name: format!("{vendor} {product}"),
            connector,
        })
        .collect())
}

#[cfg(test)]
mod tests {
    /// Needs a running GNOME session: `cargo test -- --ignored`.
    #[test]
    #[ignore]
    fn lists_monitors() {
        let screens = super::list();
        for screen in &screens {
            println!("{} {} {}", screen.connector, screen.name, screen.primary);
        }
        assert!(!screens.is_empty());
    }
}
