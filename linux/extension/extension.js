import Gio from 'gi://Gio';
import GioUnix from 'gi://GioUnix';
import GLib from 'gi://GLib';
import Clutter from 'gi://Clutter';
import St from 'gi://St';

import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import * as PanelMenu from 'resource:///org/gnome/shell/ui/panelMenu.js';

const APP_ID = 'io.github.katibang.KatiBang';
const OBJECT = '/io/github/katibang/KatiBang';

export default class KatiBangExtension extends Extension {
    enable() {
        this._cancellable = new Gio.Cancellable();
        this._secondary = new Map();
        this._button = new PanelMenu.Button(0.0, 'Kati Bang', true);
        this._label = this._contents(this._button);
        Main.panel.addToStatusArea(this.uuid, this._button, 0, 'right');
        this._update();
        this._timer = GLib.timeout_add_seconds(GLib.PRIORITY_DEFAULT, 5, () => {
            this._update();
            return GLib.SOURCE_CONTINUE;
        });
    }

    disable() {
        GLib.Source.remove(this._timer);
        this._cancellable.cancel();
        for (const {button} of this._secondary.values())
            button.destroy();
        this._secondary.clear();
        this._button.destroy();
        this._button = null;
        this._label = null;
    }

    _contents(button) {
        const box = new St.BoxLayout({style_class: 'panel-status-indicators-box'});
        const label = new St.Label({text: 'Kati Bang', y_align: Clutter.ActorAlign.CENTER});
        box.add_child(new St.Icon({icon_name: APP_ID, icon_size: 16}));
        box.add_child(label);
        if (button instanceof St.Button)
            button.set_child(box);
        else
            button.add_child(box);
        button.connect('button-release-event', (_actor, event) => {
            if (event.get_button() !== 1)
                return Clutter.EVENT_PROPAGATE;
            this._open();
            return Clutter.EVENT_STOP;
        });
        button.connect('key-press-event', (_actor, event) => {
            if (![Clutter.KEY_Return, Clutter.KEY_space].includes(event.get_key_symbol()))
                return Clutter.EVENT_PROPAGATE;
            this._open();
            return Clutter.EVENT_STOP;
        });
        return label;
    }

    _syncPanels() {
        const panels = (global.dashToPanel?.panels ?? []).filter(panel =>
            panel._rightBox && panel._rightBox !== Main.panel._rightBox);
        for (const [panel, {button}] of this._secondary) {
            if (!panels.includes(panel))
                button.destroy();
        }
        for (const panel of panels) {
            if (this._secondary.has(panel))
                continue;
            const button = new St.Button({style_class: 'panel-button', can_focus: true});
            const label = this._contents(button);
            this._secondary.set(panel, {button, label});
            button.connect('destroy', () => this._secondary.delete(panel));
            panel._rightBox.add_child(button);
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
                    // There is no app process when the window has been closed.
                }
                if (!token.is_cancelled())
                    reply(value);
            });
    }

    _update() {
        this._syncPanels();
        this._call('GetStatus', result => {
            let text = 'Kati Bang';
            if (!result)
                this._startBackground();
            if (result) {
                const [payload] = result.deepUnpack();
                const status = JSON.parse(payload);
                if (status.target > 0) {
                    const minutes = Math.max(0, Math.ceil((status.target - Date.now() / 1000) / 60));
                    const remaining = minutes >= 60
                        ? `${Math.floor(minutes / 60)}h ${minutes % 60}m`
                        : `${minutes}m`;
                    text = `\u2067${status.prayer}\u2069 ${status.time} · ${remaining} left`;
                } else {
                    text = 'Kati Bang · —';
                }
            }
            for (const {button, label} of [
                {button: this._button, label: this._label}, ...this._secondary.values(),
            ]) {
                label.set_text(text);
                button.set_accessible_name(text);
            }
        });
    }

    // Keep the panel countdown alive: start the app hidden when it is not running.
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
}
