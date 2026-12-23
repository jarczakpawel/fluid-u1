from pathlib import Path
from threading import Event
from tkinter import ttk

from PIL import Image, ImageColor

from fluid_installer_theme import ACCENT, MUTED, RAIL


TRACK_NAME = "installer-music.wav"
TRACK_TITLE = "16-bit Code - LaNova & Nicole"
SAMPLE_RATE = 48000


def find_track():
    directory = Path(__file__).resolve().parent
    for candidate in (
        directory / TRACK_NAME,
        directory.parent / "build" / "fluid-ssh-installer-media" / TRACK_NAME,
    ):
        if candidate.is_file():
            return candidate
    return None


class InstallerMusic(ttk.Button):
    def __init__(self, rail, theme, track):
        super().__init__(rail, text=theme.tr("Włącz muzykę"), style="Music.TButton",
                         image=theme.icon("speaker-off", MUTED, 19), compound="image",
                         command=self.toggle, takefocus=True)
        self.rail = rail
        self.theme = theme
        self.track = track
        self.device = None
        self.source = None
        self.check_timer = None
        self.ended = Event()

        self.shade = self.make_shade()
        self.shade_item = rail.create_image(0, 0, image=self.shade, anchor="sw")
        self.button_item = rail.create_window(0, 0, window=self, anchor="w")
        self.title_item = rail.create_text(0, 0, text=TRACK_TITLE, fill="#d6e0e4",
                                           font=theme.font(13), anchor="w")
        self.position_handler = rail.bind("<Configure>", self.position, add="+")
        self.position()

    def make_shade(self):
        px = self.theme.px
        width, height = px(self.rail.min_width), px(104)
        rgb = ImageColor.getrgb(RAIL)
        horizontal = []
        for x in range(width):
            opacity = 214 + 41 * max(0, min(1, (px(75) - x) / px(15)))
            horizontal.append(min(1, (width - x) / px(45)) * opacity)
        vertical = [min(1, y / px(17))**1.7 for y in range(height)]
        shade = Image.new("RGBA", (width, height))
        shade.putdata([(*rgb, round(y * x)) for y in vertical for x in horizontal])
        return self.theme.picture(shade)

    def position(self, _event=None):
        px = self.theme.px
        bottom = self.rail.winfo_height()
        self.rail.coords(self.shade_item, 0, bottom)
        self.rail.coords(self.button_item, px(20), bottom - px(67))
        self.rail.coords(self.title_item, px(66), bottom - px(67))

    def toggle(self):
        if self.device is not None:
            self.stop()
            return
        try:
            import miniaudio
        except ImportError:
            self.show_error()
            return

        self.ended.clear()
        try:
            self.source = miniaudio.stream_file(str(self.track), sample_rate=SAMPLE_RATE)
            stream = miniaudio.stream_with_callbacks(self.source, end_callback=self.ended.set)
            next(stream)
            self.device = miniaudio.PlaybackDevice(sample_rate=SAMPLE_RATE, buffersize_msec=60,
                                                    thread_prio=miniaudio.ThreadPriority.NORMAL,
                                                    app_name="FluidU1 SSH Installer")
            if self.device.backend.lower() == "null":
                raise miniaudio.MiniaudioError("No audio output")
            self.device.start(stream)
        except (miniaudio.MiniaudioError, OSError):
            self.stop()
            self.show_error()
            return

        self.relabel()
        self.check_timer = self.after(120, self.check_end)

    def check_end(self):
        self.check_timer = None
        if self.ended.is_set():
            self.stop()
        else:
            self.check_timer = self.after(120, self.check_end)

    def release_audio(self):
        if self.check_timer is not None:
            self.after_cancel(self.check_timer)
            self.check_timer = None
        if self.device is not None:
            self.device.close()
            self.device = None
        if self.source is not None:
            self.source.close()
            self.source = None

    def stop(self):
        self.release_audio()
        self.relabel()

    def relabel(self):
        playing = self.device is not None
        self.configure(text=self.theme.tr("Wyłącz muzykę" if playing else "Włącz muzykę"),
                       image=self.theme.icon("speaker" if playing else "speaker-off", ACCENT if playing else MUTED, 19))

    def show_error(self):
        self.theme.confirm(self.winfo_toplevel(), "Muzyka niedostępna",
                           "Sprawdź urządzenie wyjściowe audio i spróbuj ponownie.", symbol="speaker-off")

    def destroy(self):
        self.release_audio()
        self.rail.unbind("<Configure>", self.position_handler)
        self.rail.delete(self.shade_item, self.button_item, self.title_item)
        super().destroy()
