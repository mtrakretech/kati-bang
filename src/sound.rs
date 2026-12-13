//! Kati Bang's own notification sounds, played with whatever audio tool the desktop has.

use crate::settings::Tone;
use std::{fs, path::PathBuf, process::Command};

fn file(tone: Tone) -> Option<PathBuf> {
    let (name, bytes): (&str, &[u8]) = match tone {
        Tone::Chime => ("chime.wav", include_bytes!("../assets/sounds/chime.wav")),
        Tone::Bell => ("bell.wav", include_bytes!("../assets/sounds/bell.wav")),
        Tone::Desktop => return None,
    };
    let dir = crate::Dirs::new().cache;
    let path = dir.join(name);
    if fs::metadata(&path).map_or(true, |m| m.len() != bytes.len() as u64) {
        fs::create_dir_all(&dir).ok()?;
        fs::write(&path, bytes).ok()?;
    }
    Some(path)
}

/// Play `tone` in the background. Returns false when the desktop should play its own sound.
pub fn play(tone: Tone) -> bool {
    let Some(path) = file(tone) else {
        return false;
    };
    let players: [(&str, &[&str]); 4] = [
        ("pw-play", &[]),
        ("paplay", &[]),
        ("canberra-gtk-play", &["-f"]),
        ("aplay", &["-q"]),
    ];
    let installed = players.into_iter().find(|(player, _)| {
        std::env::var_os("PATH")
            .is_some_and(|dirs| std::env::split_paths(&dirs).any(|d| d.join(player).is_file()))
    });
    let Some((player, args)) = installed else {
        return false;
    };
    std::thread::spawn(move || {
        if let Err(error) = Command::new(player).args(args).arg(path).status() {
            eprintln!("Could not play notification sound: {error}");
        }
    });
    true
}
