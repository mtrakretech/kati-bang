import Gio from 'gi://Gio';
import GioUnix from 'gi://GioUnix';
import GLib from 'gi://GLib';
import Clutter from 'gi://Clutter';
import St from 'gi://St';

import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import * as PanelMenu from 'resource:///org/gnome/shell/ui/panelMenu.js';
import * as PopupMenu from 'resource:///org/gnome/shell/ui/popupMenu.js';

const APP_ID = 'io.github.katibang.KatiBang';
const OBJECT = '/io/github/katibang/KatiBang';

export default class KatiBangExtension extends Extension {
    enable() {
        this._cancellable = new Gio.Cancellable();
        this._buttons = [];
        this._secondary = new Map();
        const main = this._createButton(() => this._primaryMonitor());
        Main.panel.addToStatusArea(this.uuid, main, 0, 'right');
        this._update();
        this._timer = GLib.timeout_add_seconds(GLib.PRIORITY_DEFAULT, 2, () => {
            this._update();
            return GLib.SOURCE_CONTINUE;
        });
    }

    disable() {
        GLib.Source.remove(this._timer);
        this._cancellable.cancel();
        for (const button of this._secondary.values())
            button.destroy();
        this._secondary.clear();
        for (const {button} of this._buttons)
            button.destroy();
        this._buttons = [];
    }

    // Left click opens the window; right click shows Open / Quit.
    _primaryMonitor() {
        const panel = (global.dashToPanel?.panels ?? []).find(
            item => item._rightBox === Main.panel._rightBox);
        return panel?.monitor?.index ?? Main.layoutManager.primaryIndex;
    }

    _createButton(monitor) {
        const button = new PanelMenu.Button(0.0, 'Kati Bang', false);
        const box = new St.BoxLayout({style_class: 'panel-status-indicators-box'});
        const icon = new St.Icon({icon_name: APP_ID, icon_size: 16});
        const label = new St.Label({text: 'Kati Bang', y_align: Clutter.ActorAlign.CENTER});
        // The text is built left-to-right by the app; stop RTL detection from reordering it.
        label.set_text_direction(Clutter.TextDirection.LTR);
        // Kurdish in Zain, Latin in the panel's usual font.
        label.set_style('font-family: "Cantarell", "Zain", sans-serif; font-feature-settings: "tnum";');
        label.clutter_text.set_text_direction(Clutter.TextDirection.LTR);
        box.add_child(icon);
        box.add_child(label);
        button.add_child(box);

        const status = new PopupMenu.PopupMenuItem('Kati Bang', {reactive: false});
        button.menu.addMenuItem(status);
        button.menu.addMenuItem(new PopupMenu.PopupSeparatorMenuItem());
        button.menu.addAction('Show Kati Bang', () => this._open());
        button.menu.addAction('Quit Kati Bang completely', () => this._quit());
        button.menu.addAction('Force stop', () => this._forceStop());

        button.connect('event', (_actor, event) => {
            const type = event.type();
            if (type === Clutter.EventType.BUTTON_PRESS && event.get_button() === 1) {
                this._open();
                return Clutter.EVENT_STOP;
            }
            if (type === Clutter.EventType.KEY_PRESS &&
                [Clutter.KEY_Return, Clutter.KEY_space].includes(event.get_key_symbol())) {
                this._open();
                return Clutter.EVENT_STOP;
            }
            return Clutter.EVENT_PROPAGATE;
        });
        const entry = {button, icon, label, status, monitor};
        this._buttons.push(entry);
        button.connect('destroy', () => {
            this._buttons = this._buttons.filter(item => item !== entry);
        });
        return button;
    }

    // Dash to Panel can show extra panels on other monitors.
    _syncPanels() {
        const panels = (global.dashToPanel?.panels ?? []).filter(panel =>
            panel._rightBox && panel._rightBox !== Main.panel._rightBox);
        for (const [panel, button] of this._secondary) {
            if (!panels.includes(panel))
                button.destroy();
        }
        for (const panel of panels) {
            if (this._secondary.has(panel))
                continue;
            const button = this._createButton(() => panel.monitor?.index);
            Main.panel.menuManager.addMenu(button.menu);
            this._secondary.set(panel, button);
            button.connect('destroy', () => this._secondary.delete(panel));
            panel._rightBox.add_child(button.container);
        }
    }

    _call(method, reply) {
        const token = this._cancellable;
        Gio.DBus.session.call(
            APP_ID, OBJECT, APP_ID, method, null, null,
            Gio.DBusCallFlags.NO_AUTO_START, 2000, token,
            (connection, result) => {
                let value = null;
                try {
                    value = connection.call_finish(result);
                } catch {
                    // The app is not running.
                }
                if (!token.is_cancelled())
                    reply?.(value);
            });
    }

    _quitFlag() {
        return GLib.build_filenamev([GLib.get_user_cache_dir(), 'kati-bang', 'quit']);
    }

    _update() {
        this._syncPanels();
        this._call('GetStatus', result => {
            let status = null;
            if (result) {
                const [payload] = result.deepUnpack();
                status = JSON.parse(payload);
            } else if (!GLib.file_test(this._quitFlag(), GLib.FileTest.EXISTS)) {
                this._startBackground();
            }
            const screens = this._screens(status?.screens ?? {});
            for (const entry of this._buttons) {
                const screen = screens.get(entry.monitor()) ?? status;
                const text = screen?.panel || 'Kati Bang';
                const detail = status ? status.detail || text : 'Kati Bang is not running';
                entry.label.set_text(text);
                entry.icon.visible = screen?.show_icon !== false;
                entry.status.label.set_text(detail);
                entry.button.set_accessible_name(detail);
                entry.button.container.visible = screen?.visible !== false;
            }
        });
    }

    // Per-monitor settings, from connector name (DP-2) to monitor index.
    _screens(settings) {
        const manager = global.backend.get_monitor_manager();
        const screens = new Map();
        for (const [connector, screen] of Object.entries(settings)) {
            const index = manager.get_monitor_for_connector(connector);
            if (index >= 0)
                screens.set(index, screen);
        }
        return screens;
    }

    // Keep the countdown alive: start the app hidden unless the user quit it.
    _startBackground() {
        const now = GLib.get_monotonic_time();
        if (this._lastStart && now - this._lastStart < 60 * GLib.USEC_PER_SEC)
            return;
        this._lastStart = now;
        const local = GLib.build_filenamev([GLib.get_home_dir(), '.local', 'bin', 'kati-bang']);
        const binary = GLib.file_test(local, GLib.FileTest.IS_EXECUTABLE)
            ? local : GLib.find_program_in_path('kati-bang');
        if (!binary)
            return;
        try {
            Gio.Subprocess.new([binary, '--background'], Gio.SubprocessFlags.NONE);
        } catch (error) {
            console.warn(`Kati Bang: could not start ${binary}: ${error.message}`);
        }
    }

    _open() {
        this._call('Open', result => {
            if (!result)
                GioUnix.DesktopAppInfo.new(`${APP_ID}.desktop`)?.launch([], null);
            this._update();
        });
    }

    // Ask the app to end at once; if it does not answer, kill the process.
    _forceStop() {
        this._call('ForceStop', () => {});
        GLib.timeout_add(GLib.PRIORITY_DEFAULT, 1000, () => {
            try {
                GLib.mkdir_with_parents(GLib.path_get_dirname(this._quitFlag()), 0o755);
                GLib.file_set_contents(this._quitFlag(), '');
                Gio.Subprocess.new(['pkill', '-KILL', '-x', 'kati-bang'], Gio.SubprocessFlags.NONE);
            } catch (error) {
                console.warn(`Kati Bang: force stop failed: ${error.message}`);
            }
            this._update();
            return GLib.SOURCE_REMOVE;
        });
    }

    _quit() {
        this._call('Quit', () => GLib.timeout_add(GLib.PRIORITY_DEFAULT, 500, () => {
            this._update();
            return GLib.SOURCE_REMOVE;
        }));
    }
}
