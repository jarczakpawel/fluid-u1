import ctypes
import math
import sys
import time
import tkinter as tk
from pathlib import Path
from tkinter import font, ttk

from PIL import Image, ImageColor, ImageDraw, ImageTk


RAIL = "#091214"
SURFACE = "#151f25"
PANEL = "#1c282f"
FIELD = "#111a1f"
LINE = "#32434d"
TEXT = "#edf3f3"
MUTED = "#a9bbc4"
DIM = "#8da1ad"
ACCENT = "#ff9b50"
INK = "#251709"
SUCCESS = "#8ed7b9"
DANGER = "#ffaca4"
ARTWORK = Path(__file__).with_name("fluid-installer-art.webp")
ART_FPS = 24

GLYPHS = {
    "package": (((12, 2), (21, 7), (21, 17), (12, 22), (3, 17), (3, 7), (12, 2)),
                ((3, 7), (12, 12), (21, 7)), ((12, 12), (12, 22)), ((8, 4.3), (17, 9.3))),
    "printer": (((5, 3), (19, 3), (20, 4), (20, 20), (4, 20), (4, 4), (5, 3)),
                ((7, 6), (17, 6), (17, 16), (7, 16), (7, 6)),
                ((10, 9), (14, 9), (12, 12), (12, 13)), ((7, 20), (7, 22)), ((17, 20), (17, 22))),
    "download": (((12, 3), (12, 15)), ((7, 10), (12, 15), (17, 10)),
                 ((4, 15), (4, 20), (20, 20), (20, 15))),
    "folder": (((3, 6), (9, 6), (11, 8), (21, 8), (21, 19), (3, 19), (3, 6)),),
    "network": (((3, 8), (7, 5), (12, 4), (17, 5), (21, 8)),
                ((6, 12), (9, 10), (12, 9.4), (15, 10), (18, 12)),
                ((9, 16), (12, 14.3), (15, 16)), ((12, 19.5), (12, 20.5))),
    "next": (((4, 12), (19, 12)), ((13, 6), (19, 12), (13, 18))),
    "back": (((20, 12), (5, 12)), ((11, 6), (5, 12), (11, 18))),
    "chevron": (((6, 9), (12, 15), (18, 9)),),
    "check": (((5, 12), (10, 17), (19, 7)),),
    "key": (((10.5, 12.5), (20.5, 12.5), (20.5, 16), (17, 16), (17, 19), (14, 19), (14, 16), (10, 16)),),
    "alert": (((12, 3), (22, 20), (2, 20), (12, 3)), ((12, 9), (12, 13)), ((12, 16), (12, 16.6))),
    "restart": (((20, 11), (19, 7), (16, 4.5), (12, 3.5), (8, 4.5), (5, 7.5), (4, 12),
                 (5, 16), (8, 19), (12, 20.5), (16, 19), (19, 16)),
                ((16, 10), (20, 11), (21, 6))),
}
SPEAKER = ((3, 9), (7, 9), (12, 5), (12, 19), (7, 15), (3, 15), (3, 9))
GLYPHS["speaker"] = (SPEAKER, ((15.5, 9), (17, 10.5), (17.5, 12), (17, 13.5), (15.5, 15)),
                     ((18, 6.5), (20, 8.5), (21, 12), (20, 15.5), (18, 17.5)))
GLYPHS["speaker-off"] = (SPEAKER, ((16, 9.5), (21, 14.5)), ((16, 14.5), (21, 9.5)))


def cubic_path(start, segments):
    points = [start]
    for first, second, end in segments:
        x, y = points[-1]
        for index in range(1, 19):
            t = index / 18
            u = 1 - t
            points.append((
                u**3 * x + 3 * u**2 * t * first[0] + 3 * u * t**2 * second[0] + t**3 * end[0],
                u**3 * y + 3 * u**2 * t * first[1] + 3 * u * t**2 * second[1] + t**3 * end[1],
            ))
    return points


def dark_titlebar(window):
    if sys.platform != "win32":
        return
    try:
        get_ancestor = ctypes.windll.user32.GetAncestor
        get_ancestor.argtypes = (ctypes.c_void_p, ctypes.c_uint)
        get_ancestor.restype = ctypes.c_void_p
        handle = get_ancestor(window.winfo_id(), 2)
        value = ctypes.c_int(1)
        set_attribute = ctypes.windll.dwmapi.DwmSetWindowAttribute
        set_attribute.argtypes = (ctypes.c_void_p, ctypes.c_uint, ctypes.c_void_p, ctypes.c_uint)
        if set_attribute(handle, 20, ctypes.byref(value), ctypes.sizeof(value)):
            set_attribute(handle, 19, ctypes.byref(value), ctypes.sizeof(value))
    except (AttributeError, OSError, tk.TclError):
        pass


def motion_allowed():
    if sys.platform == "win32":
        enabled = ctypes.c_int(1)
        if ctypes.windll.user32.SystemParametersInfoW(0x1042, 0, ctypes.byref(enabled), 0):
            return bool(enabled.value)
    return True


class InstallerTheme:
    def __init__(self, root):
        self.root = root
        self.tr = str
        self.scale = min(1.6, max(0.8, root.winfo_fpixels("1i") / 96),
                         root.winfo_screenwidth() / 880, root.winfo_screenheight() / 690)
        fonts = {name.casefold(): name for name in font.families(root)}
        self.family = next((fonts[name] for name in ("segoe ui variable", "segoe ui", "inter", "dejavu sans")
                            if name in fonts), font.nametofont("TkDefaultFont", root=root).actual("family"))
        self.display = fonts.get("segoe ui variable display", self.family)
        self.mono = fonts.get("consolas", fonts.get("dejavu sans mono", "Courier"))
        self.images = {}
        self.motion = motion_allowed()
        root.configure(bg=SURFACE)
        style = self.style = ttk.Style(root)
        style.theme_use("clam")
        style.configure(".", background=SURFACE, foreground=TEXT, font=self.font(15))
        for name, fg, bg, size, weight in (
            ("Title", TEXT, SURFACE, 43, "bold"), ("Lead", MUTED, SURFACE, 16, "normal"),
            ("Header", TEXT, SURFACE, 15, "bold"), ("Step", ACCENT, SURFACE, 13, "bold"),
            ("Muted", MUTED, SURFACE, 14, "normal"), ("Status", MUTED, SURFACE, 13, "normal"),
            ("Error", DANGER, SURFACE, 13, "normal"), ("Success", SUCCESS, SURFACE, 13, "normal"),
            ("Field", TEXT, PANEL, 14, "bold"), ("FieldHelp", MUTED, PANEL, 13, "normal"),
            ("PanelTitle", TEXT, PANEL, 17, "bold"), ("PanelText", MUTED, PANEL, 14, "normal"),
            ("PanelError", DANGER, PANEL, 14, "normal"), ("PanelSuccess", SUCCESS, PANEL, 16, "bold"),
            ("PanelIcon", TEXT, PANEL, 14, "normal"), ("DialogTitle", TEXT, SURFACE, 24, "bold"),
        ):
            style.configure(name + ".TLabel", foreground=fg, background=bg,
                            font=self.font(size, weight, display=name in ("Title", "DialogTitle")))
        style.configure("PanelInterior.TFrame", background=PANEL)
        style.configure("TSeparator", background=LINE, lightcolor=LINE, darkcolor=LINE, bordercolor=LINE)
        style.configure("Vertical.TScrollbar", background=LINE, troughcolor=SURFACE, arrowcolor=MUTED,
                        bordercolor=SURFACE, lightcolor=LINE, darkcolor=LINE)
        style.configure("Horizontal.TProgressbar", background=ACCENT, troughcolor=FIELD,
                        bordercolor=FIELD, lightcolor=ACCENT, darkcolor=ACCENT, thickness=self.px(6))

        self.frame_style("Panel", PANEL, LINE, 17)
        self.frame_style("Segments", FIELD, LINE, 12)
        self.button_style("TButton", "secondary", "#283943", "#2e414b", "#3b515d", "#24333c", TEXT,
                          backdrop=PANEL)
        self.button_style("Accent.TButton", "primary", "#ffaf66", "#ff9144", "#ffc089", "#ec8037", INK)
        self.button_style("Ghost.TButton", "ghost", SURFACE, SURFACE, "#22313a", "#1d2931", MUTED)
        self.button_style("Music.TButton", "music", "#1a262d", "#19242a", "#293b45", "#1e3038", MUTED,
                          backdrop=RAIL, padding=(8, 7))
        self.segment_style()
        self.field_styles()
        root.option_add("*TEntry.font", self.font(15))
        root.option_add("*TCombobox.font", self.font(15))
        for option, value in (
            ("background", FIELD), ("foreground", TEXT), ("selectBackground", ACCENT),
            ("selectForeground", INK), ("font", self.font(15)), ("borderWidth", 0),
        ):
            root.option_add(f"*TCombobox*Listbox.{option}", value)

    def px(self, value):
        return round(value * self.scale)

    def font(self, size, weight="normal", *, display=False, mono=False):
        family = self.mono if mono else self.display if display else self.family
        return family, -self.px(size), weight

    def picture(self, image):
        return ImageTk.PhotoImage(image, master=self.root)

    def tile(self, key, top, bottom, stroke, radius, backdrop=SURFACE):
        radius = self.px(radius)
        border = radius + self.px(2)
        size = 2 * border + self.px(5)
        samples = 3
        edge = size * samples
        first, last = ImageColor.getrgb(top), ImageColor.getrgb(bottom)
        gradient = Image.new("RGBA", (edge, edge))
        draw = ImageDraw.Draw(gradient)
        for y in range(edge):
            t = y / (edge - 1)
            color = tuple(round(a + (b - a) * t) for a, b in zip(first, last))
            draw.line((0, y, edge, y), fill=color)
        mask = Image.new("L", gradient.size)
        ImageDraw.Draw(mask).rounded_rectangle((0, 0, edge - 1, edge - 1), radius * samples, fill=255)
        gradient.putalpha(mask)
        ImageDraw.Draw(gradient).rounded_rectangle((0, 0, edge - 1, edge - 1), radius * samples,
                                                    outline=stroke, width=samples)
        tile = Image.alpha_composite(Image.new("RGBA", gradient.size, backdrop), gradient)
        image = self.picture(tile.resize((size, size), Image.Resampling.LANCZOS))
        self.images[key] = image
        return image, border

    def frame_style(self, name, fill, stroke, radius):
        image, border = self.tile(name, fill, fill, stroke, radius)
        element = f"Fluid.{name}.border"
        self.style.element_create(element, "image", image, border=border, padding=0, sticky="nsew")
        self.style.layout(name + ".TFrame", [(element, {"sticky": "nsew", "children": [
            ("Frame.padding", {"sticky": "nsew"})]})])

    def button_style(self, style_name, name, top, bottom, hover, pressed, foreground, *,
                     backdrop=SURFACE, padding=(18, 12)):
        stroke = "#ffbc80" if name == "primary" else backdrop if name == "ghost" else LINE
        normal, border = self.tile(name, top, bottom, stroke, 10, backdrop)
        over, _ = self.tile(name + "hover", hover, bottom, hover, 10, backdrop)
        down, _ = self.tile(name + "down", pressed, pressed, pressed, 10, backdrop)
        focus, _ = self.tile(name + "focus", top, bottom, TEXT if name == "primary" else ACCENT, 10, backdrop)
        disabled, _ = self.tile(name + "disabled", PANEL, PANEL, LINE, 10, backdrop)
        element = f"Fluid.{name}.button"
        self.style.element_create(element, "image", normal, ("disabled", disabled), ("pressed", down),
                                  ("focus", focus), ("active", over), border=border, padding=0, sticky="nsew")
        self.style.layout(style_name, [(element, {"sticky": "nsew", "children": [
            ("Button.padding", {"sticky": "nsew", "children": [("Button.label", {"sticky": "nsew"})]})]})])
        self.style.configure(style_name, background=backdrop, foreground=foreground, font=self.font(15, "bold"),
                             padding=tuple(self.px(value) for value in padding), anchor="center")
        self.style.map(style_name, foreground=[("disabled", DIM)])

    def segment_style(self):
        normal, border = self.tile("segment", FIELD, FIELD, FIELD, 8, FIELD)
        hover, _ = self.tile("segmentHover", "#202e36", "#202e36", "#202e36", 8, FIELD)
        checked, _ = self.tile("segmentSelected", "#293841", "#25343c", "#4c5f6c", 8, FIELD)
        focus, _ = self.tile("segmentFocus", "#24333c", "#24333c", ACCENT, 8, FIELD)
        element = "Fluid.source.segment"
        self.style.element_create(element, "image", normal, ("focus", focus), ("selected", checked),
                                  ("active", hover), border=border, padding=0, sticky="nsew")
        name = "Source.TRadiobutton"
        self.style.layout(name, [(element, {"sticky": "nsew", "children": [
            ("Radiobutton.padding", {"sticky": "nsew", "children": [
                ("Radiobutton.label", {"sticky": "nsew"})]})]})])
        self.style.configure(name, foreground=MUTED, padding=(self.px(12), self.px(8)),
                             font=self.font(14, "bold"), anchor="center")
        self.style.map(name, foreground=[("selected", TEXT), ("active", TEXT)])

    def field_styles(self):
        for element, backdrop in (("Fluid.field", PANEL), ("Fluid.dialogField", SURFACE),
                                  ("Fluid.railField", RAIL)):
            normal, border = self.tile(element, FIELD, FIELD, LINE, 9, backdrop)
            focus, _ = self.tile(element + "Focus", FIELD, FIELD, ACCENT, 9, backdrop)
            self.style.element_create(element, "image", normal, ("focus", focus),
                                      border=border, padding=0, sticky="nsew")
        self.style.element_create("Fluid.Combobox.downarrow", "image", self.icon("chevron", MUTED, 17),
                                  padding=(self.px(5), 0, self.px(10), 0))
        for name, element, widget, backdrop in (
            ("TEntry", "Fluid.field", "Entry", PANEL),
            ("TCombobox", "Fluid.field", "Combobox", PANEL),
            ("Dialog.TEntry", "Fluid.dialogField", "Entry", SURFACE),
            ("Language.TCombobox", "Fluid.railField", "Combobox", RAIL),
        ):
            children = [(
                f"{widget}.padding", {"sticky": "nsew", "children": [(f"{widget}.textarea", {"sticky": "nsew"})]},
            )]
            if widget == "Combobox":
                children.insert(0, ("Fluid.Combobox.downarrow", {"side": "right", "sticky": "e"}))
            self.style.layout(name, [(element, {"sticky": "nsew", "children": children})])
            self.style.configure(name, background=backdrop, fieldbackground=FIELD, insertcolor=TEXT, foreground=TEXT,
                                 selectbackground=ACCENT, selectforeground=INK,
                                 padding=(self.px(12), self.px(11)), font=self.font(15))
            self.style.map(name, background=[("readonly", backdrop), ("disabled", backdrop)],
                           fieldbackground=[("readonly", FIELD), ("disabled", FIELD)],
                           foreground=[("disabled", DIM)])
        self.style.configure("Language.TCombobox", padding=(self.px(8), self.px(5)))

    def icon(self, name, color=TEXT, size=24, *, badge=False):
        key = (name, color, size, badge)
        if key not in self.images:
            scale = self.px(size) * 3 / 24
            image = Image.new("RGBA", (self.px(size) * 3,) * 2)
            draw = ImageDraw.Draw(image)
            if badge:
                edge = image.width - 1
                fill, stroke = ("#203631", "#36564c") if color == SUCCESS else ("#3a2a20", "#6b4830")
                draw.rounded_rectangle((0, 0, edge, edge), radius=5.8 * scale, fill=fill,
                                       outline=stroke, width=max(3, round(0.4 * scale)))

            def position(x, y):
                if badge:
                    x, y = 12 + (x - 12) * 0.57, 12 + (y - 12) * 0.57
                return x * scale, y * scale

            if name == "fluid":
                outer = cubic_path((12, 2), (
                    ((10, 5), (3.4, 9), (3.4, 14.2)), ((3.4, 19.2), (7.5, 22.2), (12, 22.2)),
                    ((17, 22.2), (20.6, 19), (20.6, 14.1)), ((20.6, 9), (15.2, 6), (12, 2)),
                ))
                draw.polygon([position(x, y) for x, y in outer], fill=color)
                highlight = cubic_path((7.2, 15.2), (
                    ((7.8, 12.9), (10.5, 15.1), (13, 12.7)), ((14.8, 11.1), (15.8, 8.9), (16.5, 11.8)),
                    ((18.4, 18.4), (10.4, 21.2), (7.2, 15.2)),
                ))
                draw.polygon([position(x, y) for x, y in highlight], fill="#5a2d17")
            else:
                stroke = scale * (1.1 if badge else 1.6)
                for path in GLYPHS[name]:
                    points = [position(x, y) for x, y in path]
                    draw.line(points, fill=color, width=max(1, round(stroke)), joint="curve")
                    for x, y in (points[0], points[-1]):
                        r = stroke / 2
                        draw.ellipse((x - r, y - r, x + r, y + r), fill=color)
                if name == "key":
                    draw.ellipse((*position(2, 8), *position(12, 18)), outline=color,
                                 width=max(1, round(stroke)))
            self.images[key] = self.picture(image.resize((self.px(size),) * 2, Image.Resampling.LANCZOS))
        return self.images[key]

    def dialog(self, parent, title, symbol):
        title = self.tr(title)
        dialog = tk.Toplevel(parent)
        dialog.withdraw()
        dialog.title(title)
        dialog.transient(parent)
        dialog.configure(bg=SURFACE)
        dialog.resizable(False, False)
        dialog.bind("<Escape>", lambda _event: dialog.destroy())
        form = ttk.Frame(dialog, padding=self.px(25))
        form.pack(fill="both", expand=True)
        header = ttk.Frame(form)
        header.pack(fill="x", pady=(0, self.px(18)))
        ttk.Label(header, image=self.icon(symbol, ACCENT, 40, badge=True)).pack(side="left", padx=(0, self.px(12)))
        ttk.Label(header, text=title, style="DialogTitle.TLabel", wraplength=self.px(420)).pack(side="left")
        return dialog, form

    def show_dialog(self, dialog, parent, focus):
        dialog.update_idletasks()
        x = parent.winfo_rootx() + (parent.winfo_width() - dialog.winfo_reqwidth()) // 2
        y = parent.winfo_rooty() + (parent.winfo_height() - dialog.winfo_reqheight()) // 2
        dialog.geometry(f"+{max(0, x)}+{max(0, y)}")
        dialog.deiconify()
        dialog.wait_visibility()
        dark_titlebar(dialog)
        dialog.grab_set()
        focus.focus_set()

    def confirm(self, parent, title, message, action=None, *, symbol="alert", detail=None):
        dialog, form = self.dialog(parent, title, symbol)
        ttk.Label(form, text=self.tr(message), wraplength=self.px(440), style="Lead.TLabel").pack(fill="x")
        if detail:
            fingerprint = ttk.Entry(form, style="Dialog.TEntry", font=self.font(13, mono=True))
            fingerprint.insert(0, detail)
            fingerprint.configure(state="readonly")
            fingerprint.pack(fill="x", pady=(self.px(13), 0))
        buttons = ttk.Frame(form)
        buttons.pack(fill="x", pady=(self.px(22), 0))
        accepted = False

        def confirm():
            nonlocal accepted
            accepted = True
            dialog.destroy()

        cancel = ttk.Button(buttons, text=self.tr("Anuluj" if action else "OK"), command=dialog.destroy,
                            style="Ghost.TButton" if action else "Accent.TButton")
        cancel.pack(side="left" if action else "right")
        if action:
            ttk.Button(buttons, text=self.tr(action), style="Accent.TButton", command=confirm).pack(side="right")
        self.show_dialog(dialog, parent, cancel)
        parent.wait_window(dialog)
        return accepted


class FluidRail(tk.Canvas):

    steps = (("Wydanie", "package"), ("Instalacja", "download"))
    subtitle_text = "Instalator SSH"
    min_width = 274
    max_width = 420
    content_width = 512

    def __init__(self, parent, theme):
        self.theme = theme
        self.width = self.min_width
        px = theme.px
        super().__init__(parent, width=px(self.width), bg=RAIL, highlightthickness=0)
        self.centers = (180, 246)
        self.selected = 0
        self.position = float(self.centers[0])
        self.transition = None
        self.started = time.monotonic()
        self.timer = None
        self.ribbon_state = None
        self.ribbons = {}
        self.label_state = None
        self.artwork = None
        self.art = None
        self.art_size = None
        self.art_index = None
        try:
            self.artwork = Image.open(ARTWORK)
        except OSError:
            pass
        self.art_item = self.create_image(0, 0, anchor="s")
        self.spine = self.create_line(px(self.width) - 1, 0, px(self.width) - 1, 0, fill="#794a2d")
        self.ribbon = self.create_image(0, px(self.position), anchor="w")
        self.create_image(px(31), px(41), image=theme.icon("fluid", ACCENT, 43), anchor="nw")
        self.create_text(px(82), px(61), text="FluidU1", fill=TEXT, anchor="w",
                         font=theme.font(38, "bold", display=True))
        self.subtitle = self.create_text(px(33), px(113), fill=MUTED, anchor="w",
                                         font=theme.font(15), width=px(self.min_width - 54))
        self.step_items = []
        for center, (label, glyph) in zip(self.centers, self.steps):
            icon = self.create_image(px(51), px(center), image=theme.icon(glyph, DIM, 24))
            caption = self.create_text(px(79), px(center), text=label, fill=MUTED,
                                       font=theme.font(16, "bold"), anchor="w")
            mark = self.create_image(px(233), px(center), image=theme.icon("check", SUCCESS, 15),
                                     state="hidden")
            self.step_items.append((icon, caption, mark))
        self.translate_labels()
        self.bind("<Configure>", lambda _event: self.draw(time.monotonic()))
        self.window_resize = parent.bind("<Configure>", self.resize_with_window, add="+")
        self.tick()

    def translate_labels(self):
        self.itemconfigure(self.subtitle, text=self.theme.tr(self.subtitle_text))
        for (_, caption, _), (label, _) in zip(self.step_items, self.steps):
            self.itemconfigure(caption, text=self.theme.tr(label))

    def resize_with_window(self, event):
        if event.widget is not self.master or not self.artwork:
            return
        target = min(event.height * self.artwork.width / self.artwork.height,
                     event.width - self.theme.px(self.content_width))
        width = max(self.min_width, min(self.max_width, round(target / self.theme.scale)))
        if width == self.width:
            return
        self.width = width
        self.configure(width=self.theme.px(width))
        for center, (_, _, mark) in zip(self.centers, self.step_items):
            self.coords(mark, self.theme.px(width - 41), self.theme.px(center))
        self.ribbons.clear()
        self.ribbon_state = None

    def draw_artwork(self, now, width, height):
        if not self.artwork or width < 2 or height < 2:
            return
        scale = min(width / self.artwork.width, height / self.artwork.height)
        size = round(self.artwork.width * scale), round(self.artwork.height * scale)
        self.coords(self.art_item, width // 2, height)
        index = 0
        if self.theme.motion:
            index = int((now - self.started) * ART_FPS) % self.artwork.n_frames
        if size == self.art_size and index == self.art_index:
            return
        try:
            self.artwork.seek(index)
            frame = self.artwork.convert("RGB").resize(size, Image.Resampling.BILINEAR)
            if size != self.art_size:
                self.art = self.theme.picture(frame)
                self.itemconfigure(self.art_item, image=self.art)
            else:
                self.art.paste(frame)
            self.art_size = size
            self.art_index = index
        except (EOFError, OSError):
            self.artwork.close()
            self.artwork = None

    def ribbon_image(self, deformation):
        if deformation in self.ribbons:
            return self.ribbons[deformation]
        width, height, center = self.width, 128, 64
        lead, tail = 3 * max(0, deformation), 3 * max(0, -deformation)
        samples = self.theme.px(width) * 3 / width
        size = self.theme.px(width) * 3, self.theme.px(height) * 3
        left, crest, upper, lower = 21, width - 66, center - 25, center + 25
        start = (width, center - 46 - lead)
        outline = cubic_path(start, (
            ((width, upper - 5), (width - 34, upper), (crest, upper)),
            ((155, upper), (83, upper), (48, upper)),
            ((30, upper), (left, center - 15), (left, center)),
            ((left, center + 15), (30, lower), (48, lower)),
            ((83, lower), (155, lower), (crest, lower)),
            ((width - 34, lower), (width, lower + 5), (width, center + 46 + tail)),
        ))
        contour = [(x * samples, y * samples) for x, y in outline]
        mask = Image.new("L", size)
        ImageDraw.Draw(mask).polygon(contour, fill=255)
        gradient = Image.new("RGBA", size)
        draw = ImageDraw.Draw(gradient)
        for row in range(size[1]):
            shade = row / size[1]
            draw.line((0, row, size[0], row), fill=(255, round(188 - 46 * shade), round(119 - 54 * shade)))
        gradient.putalpha(mask)
        draw.line(contour[4:36], fill="#ffc98e", width=max(1, self.theme.px(1)), joint="curve")
        frame = self.theme.picture(gradient.resize((self.theme.px(width), self.theme.px(height)),
                                                   Image.Resampling.LANCZOS))
        self.ribbons[deformation] = frame
        return frame

    def select(self, index):
        if index == self.selected:
            return
        self.selected = index
        self.transition = (time.monotonic(), self.position) if self.theme.motion else None
        if not self.transition:
            self.position = float(self.centers[index])
        self.draw(time.monotonic())

    def draw(self, now):
        px = self.theme.px
        height = self.winfo_height()
        deformation = 0
        target = self.centers[self.selected]
        if self.transition:
            started, origin = self.transition
            progress = min(1, (now - started) / 0.39)
            self.position = origin + (target - origin) * (1 - (1 - progress)**3)
            deformation = round(4 * math.sin(math.pi * progress)) * (1 if target < origin else -1)
            if progress >= 1:
                self.transition = None
        self.draw_artwork(now, self.winfo_width(), height)
        self.coords(self.spine, px(self.width) - 1, 0, px(self.width) - 1, height)
        self.coords(self.ribbon, 0, px(self.position))
        if deformation != self.ribbon_state:
            self.itemconfigure(self.ribbon, image=self.ribbon_image(deformation))
            self.ribbon_state = deformation
        active = next((index for index, center in enumerate(self.centers) if abs(self.position - center) < 22), None)
        label_state = (self.selected, active)
        if label_state != self.label_state:
            for index, (icon, caption, mark) in enumerate(self.step_items):
                color = INK if index == active else TEXT if index < self.selected else MUTED
                self.itemconfigure(icon, image=self.theme.icon(self.steps[index][1], color, 24))
                self.itemconfigure(caption, fill=color)
                self.itemconfigure(mark, state="normal" if index < self.selected and index != active else "hidden")
            self.label_state = label_state

    def tick(self):
        visible = self.winfo_viewable() and self.winfo_toplevel().state() != "iconic"
        now = time.monotonic()
        if visible:
            self.draw(now)
        if self.theme.motion:
            if not visible:
                delay = 250
            elif self.transition:
                delay = 16
            else:
                next_frame = (int((now - self.started) * ART_FPS) + 1) / ART_FPS
                delay = max(4, math.ceil((self.started + next_frame - time.monotonic()) * 1000))
            self.timer = self.after(delay, self.tick)

    def destroy(self):
        if self.timer is not None:
            self.after_cancel(self.timer)
        self.master.unbind("<Configure>", self.window_resize)
        if self.artwork:
            self.artwork.close()
        super().destroy()
