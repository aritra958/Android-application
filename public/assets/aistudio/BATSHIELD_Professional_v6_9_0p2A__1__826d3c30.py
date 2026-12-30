import csv
import json
import math
import random
import socket
import threading
import time
import tkinter as tk
from datetime import datetime
from pathlib import Path
from tkinter import filedialog, messagebox, ttk

try:
    import serial
    from serial.tools import list_ports
except ImportError:
    serial = None
    list_ports = None

REPORTS_FILE = Path(__file__).with_name("batshield_reports.json")

# ============================================================================
#  Theme
# ============================================================================
BG      = "#06090f"
PANEL   = "#0e1420"
CARD    = "#131b2b"
BORDER  = "#243247"
TEXT    = "#f1f5f9"
MUTED   = "#8fa3bf"
CYAN    = "#22d3ee"
GOLD    = "#d4a84f"
GREEN   = "#10b981"
AMBER   = "#f59e0b"
RED     = "#ef4444"
BLUE    = "#4a9eff"

# ============================================================================
#  BATTERY PROFILES
# ============================================================================
DEFAULT_BATTERY_PROFILES = [
    {"name": "12V Lead-Acid", "full": 12.70, "nominal": 11.90,
     "low": 11.50, "critical": 10.50, "overcharge": 15.00, "cells": 1},
    {"name": "12V AGM",       "full": 12.85, "nominal": 12.00,
     "low": 11.70, "critical": 10.50, "overcharge": 15.00, "cells": 1},
    {"name": "12V LiFePO4",   "full": 14.40, "nominal": 13.20,
     "low": 12.00, "critical": 10.00, "overcharge": 15.20, "cells": 4},
    {"name": "12V Test Pack", "full": 12.60, "nominal": 11.80,
     "low": 11.40, "critical": 10.00, "overcharge": 14.80, "cells": 1},
]

# ============================================================================
#  BUZZER + RELAY CUTOFF GATE (firmware v6.9 compatible logic)
# ============================================================================
BUZZER_MIN_TRIGGERS       = 2
RELAY_CUTOFF_MIN_TRIGGERS = 2

# ============================================================================
#  CURRENT — physical current threshold (firmware v6.9 compatible)
# ============================================================================
# currentA is displayed and evaluated directly in amperes.
# Overcurrent is triggered at 0.20 A or above.
OVERCURRENT_NORM_FACTOR = 1.0
CURR_OVERCURRENT_A      = 0.20
CURR_MOTOR_NOMINAL_A    = 0.20

# ============================================================================
#  GAS (MQ-2) — firmware v6.9 provides a 10-sample averaged ADC value
# ============================================================================
GAS_ADC_MAX              = 4095       # physical 12-bit ADC range
GAS_DIAL_MAX             = 1000       # expanded visual range for the 400-count alert threshold
GAS_SATURATION_THRESHOLD = 3900
GAS_WARN_LEVEL           = 400
GAS_CLEAR_LEVEL          = 360
GAS_ELEVATED_LEVEL       = 200
GAS_WARMUP_SEC           = 60

# ============================================================================
#  THERMAL THRESHOLDS — firmware v6.9
# ============================================================================
TEMP_WARN_C = 30.0
TEMP_CRIT_C = 32.0

# ============================================================================
#  AUTO-SAVE (5 minutes)
# ============================================================================
AUTOSAVE_INTERVAL_SEC = 300


class BarGauge(tk.Canvas):
    def __init__(self, parent, height=14, bg=CARD, **kwargs):
        super().__init__(parent, height=height, bg=bg, highlightthickness=0, **kwargs)
        self._frac = 0.0
        self._color = CYAN
        self.bind("<Configure>", lambda _e: self._redraw())

    def set(self, fraction: float, color: str) -> None:
        self._frac = max(0.0, min(1.0, fraction))
        self._color = color
        self._redraw()

    def _redraw(self) -> None:
        self.delete("all")
        w = max(self.winfo_width(), 40)
        h = max(self.winfo_height(), 10)
        self.create_rectangle(0, 1, w, h - 1, fill="#1b263b", outline=BORDER, width=1)
        fill_w = int(w * self._frac)
        if fill_w > 2:
            self.create_rectangle(1, 2, fill_w - 1, h - 2, fill=self._color, outline="")
            self.create_line(2, 3, fill_w - 2, 3, fill="#ffffff", stipple="gray25")
        for p in (0.25, 0.5, 0.75):
            x = int(w * p)
            self.create_line(x, 1, x, h - 1, fill="#0b1019", width=1)


class RoundGasAnimation(tk.Canvas):
    """Animated MQ-2 instrument dial using a 0–1000 visual scale.

    Firmware v6.9 supplies the averaged ADC reading. The dial percentage is
    display-scale utilisation, not a calibrated gas concentration in ppm.
    Raw ADC values are still shown against the physical 0–4095 range.
    """

    def __init__(self, parent, height=258, bg=CARD, **kwargs):
        super().__init__(parent, height=height, bg=bg, highlightthickness=0, **kwargs)
        self._target = 0.0
        self._shown = 0.0
        self._color = GREEN
        self._value_text = "--%"
        self._raw_text = "FIRMWARE AVG  — / 4095"
        self._state_text = "STANDBY"
        self._phase = 0.0
        self._alert = False
        self.bind("<Configure>", lambda _e: self._redraw())

    def set(self, fraction: float, color: str, value_text: str,
            state_text: str, alert: bool = False, raw_text=None) -> None:
        self._target = max(0.0, min(1.0, float(fraction)))
        self._color = color
        self._value_text = value_text
        self._state_text = state_text
        self._alert = alert
        if raw_text is not None:
            self._raw_text = raw_text

    def step_animation(self) -> None:
        # Ease the needle towards the latest filtered ADC value.
        delta = self._target - self._shown
        self._shown += delta * 0.22
        if abs(delta) < 0.001:
            self._shown = self._target
        self._phase = (self._phase + 0.115) % (2.0 * math.pi)
        self._redraw()

    @staticmethod
    def _arc_points(cx, cy, radius, fraction=1.0, steps=96):
        count = max(2, int(steps * max(0.01, fraction)))
        points = []
        for i in range(count + 1):
            part = fraction * i / count
            angle = math.radians(225.0 - 270.0 * part)
            points.extend((cx + radius * math.cos(angle),
                           cy - radius * math.sin(angle)))
        return points

    def _redraw(self) -> None:
        self.delete("all")
        w = max(self.winfo_width(), 280)
        h = max(self.winfo_height(), 245)
        cx = w * 0.5
        cy = 105
        radius = min(w * 0.29, 76)
        pulse = 0.5 + 0.5 * math.sin(self._phase)

        # Instrument header
        self.create_text(10, 13, anchor="w", text="MQ-2  /  FIRMWARE 10-SAMPLE AVERAGE",
                         fill=MUTED, font=("Segoe UI", 7, "bold"))
        self.create_text(w - 10, 13, anchor="e", text="DIAL SCALE 0–1000",
                         fill="#6f829b", font=("Segoe UI", 7, "bold"))

        # Soft halo and dial housing
        halo = self._color if (self._alert or self._shown > 0.04) else BORDER
        self.create_oval(cx-radius-18, cy-radius-18, cx+radius+18, cy+radius+18,
                         outline="#182638", width=1)
        self.create_oval(cx-radius-13, cy-radius-13, cx+radius+13, cy+radius+13,
                         outline=halo, width=1 if not self._alert else 2,
                         dash=(3, 5))
        if self._alert:
            self.create_oval(cx-radius-17-pulse*2, cy-radius-17-pulse*2,
                             cx+radius+17+pulse*2, cy+radius+17+pulse*2,
                             outline=self._color, width=1)

        # Arc track and filtered-value arc
        track = self._arc_points(cx, cy, radius, 1.0)
        self.create_line(*track, fill="#26364A", width=9,
                         capstyle=tk.ROUND, joinstyle=tk.ROUND, smooth=True)
        if self._shown > 0.002:
            active = self._arc_points(cx, cy, radius, self._shown)
            self.create_line(*active, fill=self._color, width=9,
                             capstyle=tk.ROUND, joinstyle=tk.ROUND, smooth=True)
            # Fine inner highlight gives the dial a layered instrument finish.
            inner = self._arc_points(cx, cy, radius - 6, self._shown)
            self.create_line(*inner, fill=self._color, width=1,
                             capstyle=tk.ROUND, smooth=True)

        # 51 graduated ticks, with major divisions every 10 percent.
        for tick in range(51):
            part = tick / 50.0
            angle = math.radians(225.0 - 270.0 * part)
            major = (tick % 5 == 0)
            r1 = radius + (1 if major else 3)
            r2 = radius + (12 if major else 8)
            x1, y1 = cx + r1 * math.cos(angle), cy - r1 * math.sin(angle)
            x2, y2 = cx + r2 * math.cos(angle), cy - r2 * math.sin(angle)
            tick_color = self._color if part <= self._shown + 0.001 else "#40516A"
            self.create_line(x1, y1, x2, y2, fill=tick_color,
                             width=2 if major else 1)

        # Dial labels are ADC-equivalent values on the 0–1000 display scale.
        for dial_value in (0, 250, 500, 750, 1000):
            part = dial_value / float(GAS_DIAL_MAX)
            angle = math.radians(225.0 - 270.0 * part)
            label_r = radius - 20
            lx = cx + label_r * math.cos(angle)
            ly = cy - label_r * math.sin(angle)
            self.create_text(lx, ly, text=str(dial_value), fill="#9AACC2",
                             font=("Segoe UI", 6, "bold"))

        # Needle with a dark offset for depth
        needle_angle = math.radians(225.0 - 270.0 * self._shown)
        needle_r = radius - 17
        nx = cx + needle_r * math.cos(needle_angle)
        ny = cy - needle_r * math.sin(needle_angle)
        self.create_line(cx+1, cy+2, nx+1, ny+2, fill="#03070D", width=5,
                         capstyle=tk.ROUND)
        self.create_line(cx, cy, nx, ny, fill="#F4FAFF", width=2,
                         capstyle=tk.ROUND)
        self.create_oval(cx-6, cy-6, cx+6, cy+6,
                         fill=self._color, outline="#DDFBFF", width=1)
        self.create_oval(cx-2, cy-2, cx+2, cy+2,
                         fill="#F5FFFF", outline="")

        # Main readout and state
        value_color = self._color if self._value_text != "--%" else MUTED
        self.create_text(cx, cy + 66, text=self._value_text,
                         fill=value_color, font=("Segoe UI", 20, "bold"))
        self.create_text(cx, cy + 83, text=self._state_text,
                         fill=self._color, font=("Segoe UI", 7, "bold"))
        self.create_text(cx, cy + 99, text=self._raw_text,
                         fill=MUTED, font=("Segoe UI", 7))

        # Horizontal ADC scale and moving marker
        left, right = 20, w - 20
        track_y = cy + 116
        self.create_line(left, track_y, right, track_y,
                         fill="#34455D", width=5, capstyle=tk.ROUND)
        marker_x = left + (right - left) * self._shown
        if self._shown > 0.001:
            self.create_line(left, track_y, marker_x, track_y,
                             fill=self._color, width=5, capstyle=tk.ROUND)
        # Threshold markers use the expanded 0–1000 dial scale.
        for threshold, threshold_color in ((200, AMBER), (400, RED)):
            tx = left + (right-left) * (threshold / float(GAS_DIAL_MAX))
            self.create_line(tx, track_y-6, tx, track_y+6,
                             fill=threshold_color, width=1)
        self.create_oval(marker_x-5, track_y-5, marker_x+5, track_y+5,
                         fill=self._color, outline="#F2FBFF", width=1)

        for value in (0, 200, 400, 600, 800, 1000):
            x = left + (right-left) * (value / float(GAS_DIAL_MAX))
            anchor = "center"
            if value == 0:
                anchor = "w"
            elif value == GAS_DIAL_MAX:
                anchor = "e"
            self.create_text(x, track_y+12, text=str(value), anchor="n",
                             fill="#71849D", font=("Segoe UI", 6))
        self.create_text(cx, h-10, text="DISPLAY SCALE 0–1000  •  RAW ADC 0–4095  •  NOT PPM",
                         fill="#647890", font=("Segoe UI", 6))


class ShieldLogo(tk.Canvas):
    """Small animated layered shield mark drawn natively on a Tkinter canvas."""

    def __init__(self, parent, size=48, bg=PANEL, **kwargs):
        super().__init__(parent, width=size, height=size, bg=bg,
                         highlightthickness=0, **kwargs)
        self.size = size
        self.phase = 0.0
        self.bind("<Configure>", lambda _e: self._redraw())
        self._redraw()

    def step_animation(self):
        self.phase = (self.phase + 0.075) % (2.0 * math.pi)
        self._redraw()

    def _redraw(self):
        self.delete("all")
        s = self.size
        cx = cy = s / 2
        pulse = 0.5 + 0.5 * math.sin(self.phase)
        self.create_oval(3, 3, s-3, s-3, outline="#173247", width=1)
        self.create_oval(6, 6, s-6, s-6, outline="#176274", width=1,
                         dash=(2, 5))
        # Moving orbit point
        a = self.phase * 1.25
        ox = cx + (s*0.40)*math.cos(a)
        oy = cy + (s*0.40)*math.sin(a)
        self.create_oval(ox-2, oy-2, ox+2, oy+2,
                         fill=CYAN, outline="")
        outer = [cx, 5, s-8, 12, s-10, s*0.52,
                 cx, s-4, 10, s*0.52, 8, 12]
        shadow = [outer[i] + (1.5 if i % 2 else 0) for i in range(len(outer))]
        self.create_polygon(shadow, fill="#030A12", outline="#030A12")
        self.create_polygon(outer, fill="#0B5366", outline="#45E6E8", width=1.5)
        inner = [cx, 10, s-13, 16, s-15, s*0.49,
                 cx, s-10, 15, s*0.49, 13, 16]
        self.create_polygon(inner, fill="#092334", outline="#2AAFC0", width=1)
        bolt = [cx+3, 14, cx-7, 26, cx-1, 26,
                cx-4, 37, cx+8, 23, cx+2, 23]
        self.create_polygon(bolt, fill="#E6FFFF", outline="#B8FFFF", width=1)
        self.create_line(cx-7, 12, cx-2, 8, fill="#B8FFFF",
                         width=1 + int(pulse > 0.75))


class BatshieldApp:
    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.root.title("B.A.T.S.H.I.E.L.D. v7.0 — Firmware v6.9 Compatible Console")

        sw = self.root.winfo_screenwidth()
        sh = self.root.winfo_screenheight()
        init_w = min(1360, max(1060, sw - 40))
        init_h = min(860, max(680, sh - 80))
        self.root.geometry(f"{init_w}x{init_h}")
        self.root.minsize(1060, 680)
        self.root.configure(bg=BG)

        self.running = True
        self.sim_after_id = None
        self.anim_after_id = None
        self.sim_tick = 0

        self.ser = None
        self.reader_thread = None
        self.stop_serial_event = threading.Event()

        self.wifi_sock = None
        self.wifi_thread = None
        self.stop_wifi_event = threading.Event()

        self.charge_seconds = 0
        self.warning_events = 0
        self.cutoff_events = 0
        self.peak_temp = -math.inf
        self.peak_current = 0.0
        self.min_volt = math.inf
        self.max_volt = -math.inf
        self.prev_fault = False
        self.history = []

        self.battery_profiles = [dict(p) for p in DEFAULT_BATTERY_PROFILES]
        self.active_profile = 0

        self.gas_first_seen = None
        self.gas_alert_app = False
        self.gas_state = "STANDBY"
        self.gas_filtered = 0
        self.gas_raw_last = 0
        self.gas_saturated = False

        self.active_triggers = 0
        self.buzzer_would_sound = False
        self._prev_buzzer_sound = False
        self._buzzer_fire_count = 0
        self._was_relay_energized = False

        self._last_autosave_time = time.time()
        self._autosave_counter = 0

        self._drawer_open = False
        self._drawer_width = 430
        self._drawer_x = -self._drawer_width
        self._drawer_anim_id = None

        self.latest = {
            "mode": "WORKING", "tempC": 0.0, "rot": 0.0,
            "mq2Raw": 0, "mq2Raw_raw": 0, "mq2Alert": False,
            "mq2Alert_fw": False, "mq2State": "STANDBY",
            "voltageV": 0.0, "battSocPct": None, "battState": "NO_BATTERY",
            "currentA": 0.0, "currentNormA": 0.0, "deltaAdc": 0,
            "fsrN": 0.0, "fsrSat": False,
            "relayOn": False, "fault": False, "zeroErr": False,
            "activeTriggers": 0, "buzzerWouldSound": False,
        }

        self._configure_styles()
        self._build_ui()
        self._build_saved_data_drawer()
        self._refresh_ports()
        self._update_voltage_labels()
        self._render_reports_table()
        self._render_all()
        self._autosave_tick()
        self._anim_loop()

    def _configure_styles(self) -> None:
        style = ttk.Style(self.root)
        style.theme_use("clam")
        style.configure("TCombobox", fieldbackground="#0d1421",
                        background="#162235", foreground=TEXT)
        style.configure("Pro.Treeview",
                        background="#0a0f18", fieldbackground="#0a0f18",
                        foreground=TEXT, rowheight=26, borderwidth=0,
                        font=("Segoe UI", 9))
        style.configure("Pro.Treeview.Heading",
                        background="#162033", foreground=CYAN,
                        font=("Segoe UI", 9, "bold"), relief="flat")
        style.map("Pro.Treeview", background=[("selected", "#1d3557")])

    def _btn(self, parent, text, fg, cmd, bg="#172336", padx=12, pady=6, **kw):
        return tk.Button(
            parent, text=text, command=cmd, bg=bg, fg=fg,
            activebackground="#22324d", activeforeground=fg,
            relief="flat", bd=0, padx=padx, pady=pady,
            font=("Segoe UI", 9, "bold"), cursor="hand2",
            highlightthickness=1, highlightbackground=BORDER, **kw)

    # ========================================================================
    #  UI BUILD
    # ========================================================================
    def _build_ui(self) -> None:
        host = tk.Frame(self.root, bg=BG)
        host.pack(fill="both", expand=True)

        self.scroll_canvas = tk.Canvas(host, bg=BG, highlightthickness=0)
        self.v_scroll = ttk.Scrollbar(host, orient="vertical", command=self.scroll_canvas.yview)
        self.scroll_canvas.configure(yscrollcommand=self.v_scroll.set)

        self.v_scroll.pack(side="right", fill="y")
        self.scroll_canvas.pack(side="left", fill="both", expand=True)

        outer = tk.Frame(self.scroll_canvas, bg=BG, padx=14, pady=10)
        self._outer_win_id = self.scroll_canvas.create_window((0, 0), window=outer, anchor="nw")

        outer.bind("<Configure>", lambda _e: self.scroll_canvas.configure(
            scrollregion=self.scroll_canvas.bbox("all")))
        self.scroll_canvas.bind("<Configure>", lambda e: self.scroll_canvas.itemconfig(
            self._outer_win_id, width=e.width))
        self.scroll_canvas.bind_all("<MouseWheel>", self._on_mousewheel)

        self._build_top_nav(outer)
        self._build_fault_banner(outer)
        self._build_voltage_and_sensors_cluster(outer)
        self._build_chart_and_condition_row(outer)

    def _on_mousewheel(self, event):
        if not self.running:
            return
        delta = int(-1 * (event.delta / 120)) if event.delta else 0
        if delta:
            self.scroll_canvas.yview_scroll(delta, "units")

    def _build_top_nav(self, outer):
        nav = tk.Frame(outer, bg=PANEL, highlightthickness=1,
                       highlightbackground=BORDER, padx=10, pady=6)
        nav.pack(fill="x", pady=(0, 6))

        brand = tk.Frame(nav, bg=PANEL)
        brand.pack(side="left", padx=(2, 10))
        self.brand_logo = ShieldLogo(brand, size=48, bg=PANEL)
        self.brand_logo.pack(side="left", padx=(0, 8))
        self.brand_logo.bind("<Button-1>", lambda _e: self._toggle_drawer())
        brand_text = tk.Frame(brand, bg=PANEL)
        brand_text.pack(side="left", anchor="center")
        brand_btn = tk.Button(
            brand_text, text="B.A.T.S.H.I.E.L.D.  v7.0  ·  FW v6.9",
            command=self._toggle_drawer,
            bg=PANEL, fg=TEXT, activebackground="#162235", activeforeground=CYAN,
            relief="flat", bd=0, padx=0, pady=0,
            font=("Segoe UI", 12, "bold"), cursor="hand2", anchor="w")
        brand_btn.pack(anchor="w")
        tk.Label(brand_text, text="BATTERY SAFETY  •  TELEMETRY  •  INTELLIGENCE",
                 bg=PANEL, fg=CYAN, font=("Segoe UI", 7, "bold")).pack(anchor="w", pady=(2, 0))

        self.btn_bt = self._btn(nav, "BATTERY PROFILE ▾", GOLD, self._open_battery_type_modal,
                                bg="#1b2436", padx=10, pady=5)
        self.btn_bt.pack(side="left", padx=(4, 4))

        tk.Label(nav, text="LINK", bg=PANEL, fg=MUTED,
                 font=("Segoe UI", 8, "bold")).pack(side="left", padx=(7, 4))

        self.btn_conn = self._btn(nav, "CONNECTION: DISCONNECTED",
                                  MUTED, self._open_connection_modal,
                                  bg="#1b2436", padx=10, pady=5)
        self.btn_conn.pack(side="left", padx=(4, 0))

        right_ctrl = tk.Frame(nav, bg=PANEL)
        right_ctrl.pack(side="right")

        self._btn(right_ctrl, "SNAPSHOT", CYAN, self._open_scan_modal,
                  padx=12, pady=5).pack(side="left", padx=(0, 4))
        self._btn(right_ctrl, "Save Report", GREEN, self._save_report,
                  padx=12, pady=5).pack(side="left", padx=(0, 4))
        self._btn(right_ctrl, "VISITOR DEMO", TEXT, self._toggle_sim,
                  padx=10, pady=5).pack(side="left", padx=(0, 4))
        self._btn(right_ctrl, "ZERO CURRENT (Z)", GOLD, self._send_zero,
                  padx=10, pady=5).pack(side="left")

    def _build_saved_data_drawer(self):
        self.drawer = tk.Frame(self.root, bg="#0b111d", width=self._drawer_width,
                               highlightthickness=2, highlightbackground=CYAN)
        self.drawer.place(x=self._drawer_x, y=0, relheight=1.0)
        self.drawer.pack_propagate(False)

        hdr = tk.Frame(self.drawer, bg=PANEL, padx=14, pady=12)
        hdr.pack(fill="x")
        tk.Label(hdr, text="SESSION REPORTS & SAVED DATA", bg=PANEL, fg=CYAN,
                 font=("Segoe UI", 12, "bold")).pack(side="left")
        self._btn(hdr, "CLOSE  ✕", TEXT, self._toggle_drawer, padx=8, pady=2).pack(side="right")

        btn_grp = tk.Frame(self.drawer, bg="#0b111d")
        btn_grp.pack(fill="x", padx=14, pady=10)
        self._btn(btn_grp, "SAVE SESSION", GREEN, self._save_report, padx=10, pady=5).pack(side="left", padx=(0, 4))
        self._btn(btn_grp, "Export CSV", TEXT, self._export_csv, padx=10, pady=5).pack(side="left", padx=(0, 4))
        self._btn(btn_grp, "Export JSON", TEXT, self._export_json, padx=10, pady=5).pack(side="left", padx=(0, 4))
        self._btn(btn_grp, "DELETE SELECTED", RED, self._delete_selected, padx=10, pady=5).pack(side="right")

        cols = ("saved_at", "type", "peak_temp", "peak_curr", "rating")
        self.tree = ttk.Treeview(self.drawer, columns=cols, show="headings", style="Pro.Treeview")
        for c, h, w in [
            ("saved_at", "Saved", 135), ("type", "Type", 60),
            ("peak_temp", "Peak °C", 68), ("peak_curr", "Peak A", 68), ("rating", "Health", 80),
        ]:
            self.tree.heading(c, text=h)
            self.tree.column(c, width=w, anchor="center")
        self.tree.pack(fill="both", expand=True, padx=14, pady=(0, 14))

    def _toggle_drawer(self):
        self._drawer_open = not self._drawer_open
        if self._drawer_open:
            self._render_reports_table()
            self.drawer.lift()
        self._animate_drawer()

    def _animate_drawer(self):
        if self._drawer_anim_id is not None:
            self.root.after_cancel(self._drawer_anim_id)
            self._drawer_anim_id = None
        target = 0 if self._drawer_open else -self._drawer_width
        diff = target - self._drawer_x
        if abs(diff) <= 28:
            self._drawer_x = target
            self.drawer.place(x=self._drawer_x, y=0, relheight=1.0)
            return
        self._drawer_x += int(diff * 0.35)
        self.drawer.place(x=self._drawer_x, y=0, relheight=1.0)
        self._drawer_anim_id = self.root.after(16, self._animate_drawer)

    def _build_fault_banner(self, outer):
        wrap = tk.Frame(outer, bg=PANEL, highlightthickness=1,
                        highlightbackground=BORDER, padx=10, pady=5)
        wrap.pack(fill="x", pady=(0, 6))

        self.fault_banner = tk.Label(
            wrap, text="◉  SYSTEM STATUS: ALL MONITORS NORMAL",
            bg=PANEL, fg=GREEN, font=("Segoe UI", 10, "bold"), anchor="w", padx=8, pady=2)
        self.fault_banner.pack(fill="x")

        led_row = tk.Frame(wrap, bg=PANEL)
        led_row.pack(fill="x", pady=(3, 0))

        self.led_mirror = {}
        for key, label, color, hint in [
            ("red1", "CUT-OFF", RED, "relay / current"), ("red2", "GAS / FAULT", RED, "sensor alert"),
            ("orange1", "THERMAL", AMBER, "temperature"), ("orange2", "VOLTAGE", AMBER, "battery"),
            ("blue1", "CASE FORCE", BLUE, "FSR 402"),
        ]:
            f = tk.Frame(led_row, bg=PANEL)
            f.pack(side="left", padx=(0, 14))
            dot = tk.Label(f, text="●", bg=PANEL, fg="#2a3547", font=("Segoe UI", 13))
            dot.pack(side="left")
            tk.Label(f, text=label, bg=PANEL, fg=MUTED, font=("Segoe UI", 7, "bold")).pack(side="left", padx=(2, 0))
            tk.Label(f, text=hint, bg=PANEL, fg="#5a6270", font=("Segoe UI", 7, "italic")).pack(side="left", padx=(4, 0))
            self.led_mirror[key] = {"dot": dot, "color": color, "hint": hint}

        pills = tk.Frame(led_row, bg=PANEL)
        pills.pack(side="right")
        self.mode_pill = self._pill(pills, "MODE: —", MUTED)
        self.relay_pill = self._pill(pills, "RELAY: —", MUTED)
        self.chg_pill = self._pill(pills, "CHARGING 00:00", TEXT)
        self.trigger_pill = self._pill(pills, "FLAGS 0/2", MUTED)
        self.buzzer_pill = self._pill(pills, "BUZZER SILENT", MUTED)

    def _build_voltage_and_sensors_cluster(self, outer):
        cluster = tk.Frame(outer, bg=PANEL, highlightthickness=1,
                           highlightbackground=BORDER, padx=12, pady=8)
        cluster.pack(fill="x", pady=(0, 6))

        v_top = tk.Frame(cluster, bg=PANEL)
        v_top.pack(fill="x")
        self.v_title_lbl = tk.Label(v_top, text="BATTERY VOLTAGE  ·  PROFILE: —",
                                    bg=PANEL, fg=MUTED, font=("Segoe UI", 9, "bold"))
        self.v_title_lbl.pack(side="left")
        self.v_state_lbl = tk.Label(v_top, text="STANDBY", bg=PANEL, fg=MUTED,
                                    font=("Segoe UI", 9, "bold"))
        self.v_state_lbl.pack(side="right")

        v_mid = tk.Frame(cluster, bg=PANEL)
        v_mid.pack(fill="x", pady=(2, 4))
        self.v_big_lbl = tk.Label(v_mid, text="--.-- V", bg=PANEL, fg=TEXT,
                                  font=("Segoe UI", 21, "bold"))
        self.v_big_lbl.pack(side="left")
        self.v_range_lbl = tk.Label(v_mid, text="", bg=PANEL, fg=MUTED, font=("Segoe UI", 9))
        self.v_range_lbl.pack(side="right", pady=(8, 0))

        self.volt_bar = BarGauge(cluster, height=12, bg=PANEL)
        self.volt_bar.pack(fill="x", pady=(0, 8))

        grid = tk.Frame(cluster, bg=BG, padx=4, pady=4)
        grid.pack(fill="x")
        grid.columnconfigure(0, weight=1, uniform="scol")
        grid.columnconfigure(1, weight=2, uniform="scol")
        grid.columnconfigure(2, weight=1, uniform="scol")
        grid.rowconfigure(0, weight=1, uniform="srow")
        grid.rowconfigure(1, weight=1, uniform="srow")

        self.c_rot   = self._compact_sensor_card(grid, 0, 0, "TEMP. RATE OF RISE", "DS18B20 • °C/s", CYAN)
        self.c_temp  = self._compact_sensor_card(grid, 1, 0, "TEMPERATURE", "DS18B20 • °C", CYAN)

        gas_box = tk.Frame(grid, bg=CARD, highlightthickness=1,
                           highlightbackground=BORDER, padx=10, pady=6)
        gas_box.grid(row=0, column=1, rowspan=2, sticky="nsew", padx=6)
        gh = tk.Frame(gas_box, bg=CARD)
        gh.pack(fill="x")
        tk.Label(gh, text="MQ-2 GAS SENSOR RESPONSE", bg=CARD, fg=CYAN,
                 font=("Segoe UI", 8, "bold")).pack(side="left")
        self.gas_sub_lbl = tk.Label(gh, text="SIGNAL: STANDBY", bg=CARD, fg=GREEN,
                                    font=("Segoe UI", 8, "bold"))
        self.gas_sub_lbl.pack(side="right")
        self.gas_round = RoundGasAnimation(gas_box, height=258, bg=CARD)
        self.gas_round.pack(fill="both", expand=True)

        self.c_force = self._compact_sensor_card(grid, 0, 2, "CASE FORCE", "FSR 402 • N", GREEN)
        self.c_curr  = self._compact_sensor_card(grid, 1, 2, "CHARGING CURRENT", "ACS712-05B • A", GOLD)

    def _compact_sensor_card(self, parent, row, col, title, sub, accent):
        card = tk.Frame(parent, bg=CARD, highlightthickness=1,
                        highlightbackground=BORDER, padx=10, pady=8)
        card.grid(row=row, column=col, sticky="nsew", pady=(0, 4 if row == 0 else 0))

        top = tk.Frame(card, bg=CARD)
        top.pack(fill="x")
        tk.Label(top, text=title, bg=CARD, fg=MUTED, font=("Segoe UI", 8, "bold")).pack(side="left")
        tk.Label(top, text="●", bg=CARD, fg=accent, font=("Segoe UI", 8)).pack(side="right")

        val = tk.Label(card, text="--", bg=CARD, fg=TEXT, font=("Segoe UI", 17, "bold"))
        val.pack(anchor="w", pady=(2, 2))
        bar = BarGauge(card, height=6, bg=CARD)
        bar.pack(fill="x", pady=(2, 3))
        sub_lbl = tk.Label(card, text=sub, bg=CARD, fg=MUTED, font=("Segoe UI", 8))
        sub_lbl.pack(anchor="w")
        return {"val": val, "sub": sub_lbl, "bar": bar}

    def _build_chart_and_condition_row(self, outer):
        mid = tk.Frame(outer, bg=BG)
        mid.pack(fill="x", pady=(0, 4))
        mid.columnconfigure(0, weight=3)
        mid.columnconfigure(1, weight=3)

        chart_panel = tk.Frame(mid, bg=PANEL, highlightthickness=1,
                               highlightbackground=BORDER, padx=12, pady=8)
        chart_panel.grid(row=0, column=0, sticky="nsew", padx=(0, 6))

        ch_hdr = tk.Frame(chart_panel, bg=PANEL)
        ch_hdr.pack(fill="x", pady=(0, 4))
        tk.Label(ch_hdr, text="GRAPHS — LIVE TREND", bg=PANEL, fg=TEXT,
                 font=("Segoe UI", 10, "bold")).pack(side="left")
        tk.Label(ch_hdr, text="● Temp   ● Voltage   ● Current   ● Gas",
                 bg=PANEL, fg=MUTED, font=("Segoe UI", 8)).pack(side="right")

        self.canvas = tk.Canvas(chart_panel, height=220, bg="#080d16",
                                highlightthickness=1, highlightbackground=BORDER)
        self.canvas.pack(fill="both", expand=True)

        cond_panel = tk.Frame(mid, bg=PANEL, highlightthickness=2,
                              highlightbackground=BORDER, padx=12, pady=8)
        cond_panel.grid(row=0, column=1, sticky="nsew")

        ch_top = tk.Frame(cond_panel, bg=PANEL)
        ch_top.pack(fill="x")
        tk.Label(ch_top, text="BATTERY CONDITION SUMMARY", bg=PANEL, fg=GOLD,
                 font=("Segoe UI", 10, "bold")).pack(side="left")

        right_badges = tk.Frame(ch_top, bg=PANEL)
        right_badges.pack(side="right")
        self.s_rating = tk.Label(right_badges, text="GOOD", bg=PANEL, fg=GREEN,
                                 font=("Segoe UI", 11, "bold"))
        self.s_rating.pack(side="left", padx=(0, 8))
        self.cond_score_lbl = tk.Label(right_badges, text="100%", bg=PANEL, fg=GREEN,
                                       font=("Segoe UI", 13, "bold"))
        self.cond_score_lbl.pack(side="left")

        self.cond_status_lbl = tk.Label(cond_panel, text="OPTIMAL — NOMINAL",
                                        bg=PANEL, fg=GREEN, font=("Segoe UI", 10, "bold"), anchor="w")
        self.cond_status_lbl.pack(fill="x", pady=(4, 4))

        self.cond_canvas = tk.Canvas(cond_panel, height=34, bg="#080d16",
                                     highlightthickness=1, highlightbackground=BORDER)
        self.cond_canvas.pack(fill="x", pady=(0, 6))

        self.cond_factors_lbl = tk.Label(
            cond_panel, text="Contributing indicators: Voltage · Temperature · Current · Gas · Case force",
            bg=PANEL, fg=MUTED, font=("Segoe UI", 8), justify="left", anchor="w")
        self.cond_factors_lbl.pack(fill="x", pady=(0, 8))

        status_grid = tk.Frame(cond_panel, bg=PANEL)
        status_grid.pack(fill="x")
        for col in range(3):
            status_grid.columnconfigure(col, weight=1, uniform="cstat")

        self.s_peak_t = self._kv_card(status_grid, 0, 0, "Peak Temp", "--")
        self.s_peak_c = self._kv_card(status_grid, 0, 1, "Peak Current", "--")
        self.s_volt_rng = self._kv_card(status_grid, 0, 2, "Voltage Range", "--")
        self.s_events = self._kv_card(status_grid, 1, 0, "Alert / Cutoff", "0/0")
        self.s_buzzer = self._kv_card(status_grid, 1, 1, "Buzzer Fires", "0")
        self.s_charge = self._kv_card(status_grid, 1, 2, "Charge Time", "00:00")

    def _pill(self, parent, text, fg):
        lbl = tk.Label(parent, text=text, bg="#0b111c", fg=fg,
                       font=("Segoe UI", 8, "bold"), padx=7, pady=2,
                       highlightthickness=1, highlightbackground=BORDER)
        lbl.pack(side="left", padx=(0, 5))
        return lbl

    def _kv_card(self, parent, row, col, title, value):
        c = tk.Frame(parent, bg=CARD, highlightthickness=1,
                     highlightbackground=BORDER, padx=7, pady=5)
        c.grid(row=row, column=col, sticky="nsew", padx=2, pady=2)
        tk.Label(c, text=title.upper(), bg=CARD, fg=MUTED, font=("Segoe UI", 7, "bold")).pack(anchor="w")
        v = tk.Label(c, text=value, bg=CARD, fg=TEXT, font=("Segoe UI", 9, "bold"))
        v.pack(anchor="w", pady=(1, 0))
        return v

    # ========================================================================
    #  Animation + Condition Score
    # ========================================================================
    def _anim_loop(self):
        if not self.running:
            return
        self.gas_round.step_animation()
        if hasattr(self, "brand_logo"):
            self.brand_logo.step_animation()
        self._draw_condition_bar()
        self.anim_after_id = self.root.after(95, self._anim_loop)

    def _compute_condition_score(self) -> tuple[int, str, str, str]:
        d = self.latest
        p = self._active_profile_obj()
        score = 100
        factors = []
        v = float(d.get("voltageV", 0.0))
        if v > 0.1:
            if v < p["critical"] or v > p["overcharge"]:
                score -= 35; factors.append("V-crit")
            elif v < p["low"]:
                score -= 18; factors.append("V-low")
        else:
            score -= 10; factors.append("V-none")
        temp = float(d.get("tempC", 0.0))
        if temp >= TEMP_CRIT_C: score -= 25; factors.append("T-crit")
        elif temp >= TEMP_WARN_C: score -= 12; factors.append("T-high")
        if float(d.get("rot", 0.0)) >= 0.5: score -= 15; factors.append("RoT")
        if float(d.get("currentNormA", 0.0)) >= CURR_OVERCURRENT_A: score -= 20; factors.append("OC")
        if d.get("mq2Alert"): score -= 20; factors.append("Gas")
        if d.get("fsrSat"): score -= 15; factors.append("FSR")
        if d.get("zeroErr") or d.get("fault"): score -= 20; factors.append("Fault")
        score = max(0, min(100, score))
        if score >= 80: return score, "OPTIMAL — NOMINAL", GREEN, "Factors: " + (", ".join(factors) or "All nominal")
        if score >= 50: return score, "STRESSED — CAUTION", AMBER, "Factors: " + ", ".join(factors)
        return score, "CRITICAL — CUTOFF RISK", RED, "Factors: " + ", ".join(factors)

    def _draw_condition_bar(self):
        score, label, color, factor_text = self._compute_condition_score()
        self.cond_score_lbl.config(text=f"{score}%", fg=color)
        self.cond_status_lbl.config(text=label, fg=color)
        self.cond_factors_lbl.config(text=factor_text)
        c = self.cond_canvas
        c.delete("all")
        w, h = max(c.winfo_width(), 180), max(c.winfo_height(), 28)
        c.create_rectangle(4, 5, w - 4, h - 4, fill="#05080f", outline="#263852", width=2)
        fill_w = int((w - 12) * (score / 100.0))
        if fill_w > 0:
            c.create_rectangle(6, 7, 6 + fill_w, h - 6, fill=color, outline="")

    # ========================================================================
    #  Modals + Connections + Telemetry
    # ========================================================================
    def _open_battery_type_modal(self):
        win = tk.Toplevel(self.root)
        win.title("Battery Profile Manager")
        win.configure(bg=BG)
        win.transient(self.root)
        win.grab_set()
        win.geometry("680x500")
        win.minsize(600, 420)

        header = tk.Frame(win, bg=PANEL, padx=16, pady=12)
        header.pack(fill="x", padx=12, pady=(12, 8))
        tk.Label(header, text="BATTERY PROFILE MANAGER", bg=PANEL, fg=CYAN,
                 font=("Segoe UI", 12, "bold")).pack(anchor="w")
        tk.Label(header, text="Select a profile or edit its voltage parameters.",
                 bg=PANEL, fg=MUTED, font=("Segoe UI", 9)).pack(anchor="w", pady=(3, 0))

        rows_frame = tk.Frame(win, bg=BG)
        rows_frame.pack(fill="both", expand=True, padx=12, pady=4)
        self._profile_modal_rows = rows_frame
        self._render_profile_rows(win, rows_frame)

        footer = tk.Frame(win, bg=BG)
        footer.pack(fill="x", padx=12, pady=(6, 12))
        self._btn(footer, "+ ADD BATTERY PROFILE", GREEN,
                  lambda: self._add_battery_profile(win), padx=12, pady=7).pack(side="left")
        self._btn(footer, "CLOSE", TEXT, win.destroy, padx=14, pady=7).pack(side="right")

    def _render_profile_rows(self, parent, host):
        for child in host.winfo_children():
            child.destroy()
        for i, profile in enumerate(self.battery_profiles):
            row = tk.Frame(host, bg=CARD, highlightthickness=1,
                           highlightbackground=GREEN if i == self.active_profile else BORDER,
                           padx=12, pady=9)
            row.pack(fill="x", pady=4)
            left = tk.Frame(row, bg=CARD)
            left.pack(side="left", fill="x", expand=True)
            selected = "  • ACTIVE" if i == self.active_profile else ""
            tk.Label(left, text=profile["name"] + selected, bg=CARD,
                     fg=GREEN if i == self.active_profile else TEXT,
                     font=("Segoe UI", 10, "bold")).pack(anchor="w")
            tk.Label(left,
                     text=(f"Full {profile['full']:.2f}V  ·  Nominal {profile['nominal']:.2f}V  ·  "
                           f"Low {profile['low']:.2f}V  ·  Critical {profile['critical']:.2f}V  ·  "
                           f"Overcharge {profile['overcharge']:.2f}V  ·  Cells {profile['cells']}"),
                     bg=CARD, fg=MUTED, font=("Segoe UI", 8)).pack(anchor="w", pady=(4, 0))
            actions = tk.Frame(row, bg=CARD)
            actions.pack(side="right")
            self._btn(actions, "EDIT", GOLD,
                      lambda idx=i: self._edit_battery_profile(idx, parent),
                      padx=9, pady=5).pack(side="left", padx=(0, 5))
            self._btn(actions, "USE", CYAN,
                      lambda idx=i: self._select_battery_profile(idx, parent),
                      padx=10, pady=5).pack(side="left")

    def _select_battery_profile(self, index, parent=None):
        if not 0 <= index < len(self.battery_profiles):
            return
        self.active_profile = index
        self._update_voltage_labels()
        self._render_all()
        if parent is not None and parent.winfo_exists():
            self._render_profile_rows(parent, self._profile_modal_rows)

    def _edit_battery_profile(self, index, parent=None):
        """Open the complete editor for an existing battery profile."""
        if not 0 <= index < len(self.battery_profiles):
            messagebox.showwarning("Battery profile", "The selected profile no longer exists.")
            return
        self._show_battery_profile_editor(dict(self.battery_profiles[index]), index, parent)

    def _add_battery_profile(self, parent=None):
        """Create a custom profile using the same schema as the built-in profiles."""
        profile = {
            "name": f"Custom Profile {len(self.battery_profiles) + 1}",
            "full": 12.70,
            "nominal": 12.00,
            "low": 11.50,
            "critical": 10.50,
            "overcharge": 15.00,
            "cells": 1,
        }
        self._show_battery_profile_editor(profile, None, parent)

    def _show_battery_profile_editor(self, profile, profile_index=None, parent=None):
        owner = parent if parent is not None else self.root
        win = tk.Toplevel(owner)
        win.title("Edit Battery Profile" if profile_index is not None else "Add Battery Profile")
        win.configure(bg=BG)
        win.transient(owner)
        win.grab_set()
        win.geometry("540x510")
        win.resizable(False, False)

        tk.Label(win, text="BATTERY PROFILE PARAMETERS", bg=BG, fg=CYAN,
                 font=("Segoe UI", 12, "bold")).pack(anchor="w", padx=18, pady=(16, 4))
        tk.Label(win, text="Values are used by the dashboard's profile-based voltage indicators.",
                 bg=BG, fg=MUTED, font=("Segoe UI", 8)).pack(anchor="w", padx=18, pady=(0, 12))

        fields = [
            ("Profile name", "name", str(profile.get("name", ""))),
            ("Full voltage (V)", "full", str(profile.get("full", 12.70))),
            ("Nominal voltage (V)", "nominal", str(profile.get("nominal", 12.00))),
            ("Low warning voltage (V)", "low", str(profile.get("low", 11.50))),
            ("Critical voltage (V)", "critical", str(profile.get("critical", 10.50))),
            ("Overcharge voltage (V)", "overcharge", str(profile.get("overcharge", 15.00))),
            ("Cell count", "cells", str(profile.get("cells", 1))),
        ]
        variables = {}
        form = tk.Frame(win, bg=PANEL, padx=14, pady=12)
        form.pack(fill="both", expand=True, padx=16, pady=4)
        for label_text, key, initial in fields:
            row = tk.Frame(form, bg=PANEL)
            row.pack(fill="x", pady=5)
            tk.Label(row, text=label_text, bg=PANEL, fg=MUTED,
                     font=("Segoe UI", 9), width=27, anchor="w").pack(side="left")
            var = tk.StringVar(value=initial)
            entry = tk.Entry(row, textvariable=var, bg="#0a1220", fg=TEXT,
                             insertbackground=TEXT, relief="flat", width=20,
                             highlightthickness=1, highlightbackground=BORDER,
                             font=("Segoe UI", 9))
            entry.pack(side="right", ipady=5)
            variables[key] = var

        def save_profile():
            name = variables["name"].get().strip()
            if not name:
                messagebox.showwarning("Invalid profile", "Enter a profile name.", parent=win)
                return
            if len(name) > 48:
                messagebox.showwarning("Invalid profile", "Keep the profile name under 49 characters.", parent=win)
                return
            try:
                values = {key: float(variables[key].get().strip())
                          for key in ("full", "nominal", "low", "critical", "overcharge")}
                cells = int(variables["cells"].get().strip())
            except (ValueError, TypeError):
                messagebox.showwarning("Invalid profile", "Enter valid numeric values in every field.", parent=win)
                return
            if not all(math.isfinite(v) and 0 < v <= 100 for v in values.values()):
                messagebox.showwarning("Invalid profile", "Voltage values must be finite and between 0 and 100 V.", parent=win)
                return
            if not (values["critical"] < values["low"] <= values["nominal"] <= values["full"] < values["overcharge"]):
                messagebox.showwarning(
                    "Invalid voltage order",
                    "Required order: Critical < Low ≤ Nominal ≤ Full < Overcharge.",
                    parent=win,
                )
                return
            if not 1 <= cells <= 24:
                messagebox.showwarning("Invalid cell count", "Cell count must be between 1 and 24.", parent=win)
                return

            updated = {"name": name, **values, "cells": cells}
            if profile_index is None:
                self.battery_profiles.append(updated)
                selected_index = len(self.battery_profiles) - 1
            else:
                self.battery_profiles[profile_index] = updated
                selected_index = profile_index
            self.active_profile = selected_index
            self._update_voltage_labels()
            self._render_all()
            win.destroy()
            if parent is not None and parent.winfo_exists():
                self._render_profile_rows(parent, self._profile_modal_rows)

        buttons = tk.Frame(win, bg=BG)
        buttons.pack(fill="x", padx=16, pady=(8, 14))
        self._btn(buttons, "SAVE PROFILE", GREEN, save_profile, padx=14, pady=7).pack(side="right", padx=(6, 0))
        self._btn(buttons, "CANCEL", TEXT, win.destroy, padx=14, pady=7).pack(side="right")

    def _open_connection_modal(self):
        win = tk.Toplevel(self.root)
        win.title("Connection & Device Controls")
        win.configure(bg=BG)
        win.transient(self.root)
        win.grab_set()
        win.geometry("590x350")
        win.resizable(False, False)

        tk.Label(win, text="DEVICE CONNECTION", bg=BG, fg=CYAN,
                 font=("Segoe UI", 12, "bold")).pack(anchor="w", padx=16, pady=(14, 3))
        self._conn_modal_status = tk.Label(win, text=self._conn_text_current(), bg=BG, fg=CYAN,
                                           font=("Segoe UI", 10, "bold"))
        self._conn_modal_status.pack(anchor="w", padx=16, pady=(0, 10))

        ser_row = tk.Frame(win, bg=PANEL, padx=10, pady=9)
        ser_row.pack(fill="x", padx=14, pady=4)
        self.port_var = tk.StringVar()
        self.port_combo = ttk.Combobox(ser_row, textvariable=self.port_var, width=14, state="readonly")
        self.port_combo.pack(side="left", padx=(0, 6))
        self._btn(ser_row, "REFRESH PORTS", TEXT, self._refresh_ports, padx=9, pady=5).pack(side="left", padx=(0, 6))
        self._btn(ser_row, "CONNECT USB-C", CYAN, self._toggle_serial, padx=10, pady=5).pack(side="left")
        self._refresh_ports()

        wifi_row = tk.Frame(win, bg=PANEL, padx=10, pady=9)
        wifi_row.pack(fill="x", padx=14, pady=4)
        self.wifi_ip_var = tk.StringVar(value="192.168.4.1")
        tk.Entry(wifi_row, textvariable=self.wifi_ip_var, width=15, bg="#0d1421", fg=TEXT,
                 insertbackground=TEXT, relief="flat").pack(side="left", padx=(0, 6), ipady=5)
        self.wifi_port_var = tk.StringVar(value="23")
        tk.Entry(wifi_row, textvariable=self.wifi_port_var, width=7, bg="#0d1421", fg=TEXT,
                 insertbackground=TEXT, relief="flat").pack(side="left", padx=(0, 6), ipady=5)
        self._btn(wifi_row, "CONNECT WI-FI", CYAN, self._toggle_wifi, padx=10, pady=5).pack(side="left")

        action_row = tk.Frame(win, bg=BG)
        action_row.pack(fill="x", padx=14, pady=(10, 4))
        self._btn(action_row, "RE-ZERO (Z)", GOLD,
                  lambda: self._send_zero_from_modal(win), padx=12, pady=7).pack(side="left", padx=(0, 7))
        self._btn(action_row, "DIAGNOSTICS", BLUE,
                  lambda: self._open_diagnostics_modal(win), padx=12, pady=7).pack(side="left")
        self._btn(action_row, "CLOSE", TEXT, win.destroy, padx=12, pady=7).pack(side="right")

    def _send_zero_from_modal(self, parent=None):
        try:
            hardware_connected = bool(
                (self.ser is not None and getattr(self.ser, "is_open", False)) or
                self.wifi_sock is not None
            )
            self._send_zero()
            if hardware_connected:
                messagebox.showinfo("Re-zero command", "The Z command was sent to the connected controller.", parent=parent)
            else:
                messagebox.showinfo(
                    "Local zero only",
                    "No hardware link is active. The on-screen current/zero-error values were cleared locally; no ESP32 calibration command was sent.",
                    parent=parent,
                )
        except Exception as exc:
            messagebox.showerror("Re-zero failed", str(exc), parent=parent)

    def _open_diagnostics_modal(self, parent=None):
        owner = parent if parent is not None else self.root
        win = tk.Toplevel(owner)
        win.title("BATSHIELD Diagnostics")
        win.configure(bg=BG)
        win.transient(owner)
        win.grab_set()
        win.geometry("640x500")

        d = self.latest
        p = self._active_profile_obj()
        temp = float(d.get("tempC", 0.0) or 0.0)
        voltage = float(d.get("voltageV", 0.0) or 0.0)
        current_norm = float(d.get("currentNormA", 0.0) or 0.0)
        gas_value = int(d.get("mq2Raw", 0) or 0)
        try:
            link = self._conn_text_current()
        except Exception:
            link = "DISCONNECTED"

        checks = [
            ("Connection", link, GREEN if link != "DISCONNECTED" else AMBER),
            ("Firmware gas flag", "ALERT" if d.get("mq2Alert_fw") else "CLEAR", RED if d.get("mq2Alert_fw") else GREEN),
            ("Application gas state", str(d.get("mq2State", "STANDBY")), RED if d.get("mq2Alert") else MUTED),
            ("Temperature", f"{temp:.1f} °C  /  warn {TEMP_WARN_C:.1f}  /  critical {TEMP_CRIT_C:.1f}", RED if temp >= TEMP_CRIT_C else (AMBER if temp >= TEMP_WARN_C else GREEN)),
            ("Battery profile", p["name"], CYAN),
            ("Voltage limits", f"critical {p['critical']:.2f}V  ·  low {p['low']:.2f}V  ·  overcharge {p['overcharge']:.2f}V", MUTED),
            ("Charging current", f"{float(d.get('currentA', 0.0) or 0.0):.3f} A  /  limit {CURR_OVERCURRENT_A:.2f} A", RED if float(d.get('currentA', 0.0) or 0.0) >= CURR_OVERCURRENT_A else GREEN),
            ("Gas firmware average", f"{gas_value} ADC  /  alert {GAS_WARN_LEVEL}  /  clear {GAS_CLEAR_LEVEL}", RED if d.get("mq2Alert") else GREEN),
            ("Active trigger count", f"{self.active_triggers}  /  buzzer gate {BUZZER_MIN_TRIGGERS}", RED if self.buzzer_would_sound else MUTED),
            ("Relay feedback", "ON" if d.get("relayOn") else "OFF", GREEN if d.get("relayOn") else MUTED),
            ("Firmware fault bit", "ACTIVE" if d.get("fault") else "CLEAR", RED if d.get("fault") else GREEN),
        ]
        header = tk.Frame(win, bg=PANEL, padx=14, pady=10)
        header.pack(fill="x", padx=14, pady=(14, 8))
        tk.Label(header, text="DIAGNOSTIC SUMMARY", bg=PANEL, fg=CYAN,
                 font=("Segoe UI", 11, "bold")).pack(anchor="w")
        body = tk.Frame(win, bg=BG)
        body.pack(fill="both", expand=True, padx=14, pady=4)
        for key, value, color in checks:
            row = tk.Frame(body, bg=CARD, padx=10, pady=7,
                           highlightthickness=1, highlightbackground=BORDER)
            row.pack(fill="x", pady=2)
            tk.Label(row, text=key, bg=CARD, fg=MUTED,
                     font=("Segoe UI", 8, "bold")).pack(side="left")
            tk.Label(row, text=value, bg=CARD, fg=color,
                     font=("Segoe UI", 8, "bold"), anchor="e", justify="right",
                     wraplength=390).pack(side="right", fill="x", expand=True)
        note = tk.Label(
            win,
            text="Diagnostics are informational. Confirm protective action using the physical hardware and firmware logs.",
            bg=BG, fg=MUTED, font=("Segoe UI", 8, "italic"), wraplength=600,
        )
        note.pack(fill="x", padx=16, pady=(4, 8))
        self._btn(win, "CLOSE", TEXT, win.destroy, padx=14, pady=6).pack(anchor="e", padx=16, pady=(0, 12))

    def _open_scan_modal(self):
        win = tk.Toplevel(self.root)
        win.title("System Snapshot — Live Readings & Active Flags")
        win.configure(bg=BG)
        win.transient(self.root)
        win.grab_set()
        win.geometry("760x600")
        win.minsize(680, 540)

        d = self.latest
        p = self._active_profile_obj()
        snapshot = [
            ("OPERATING MODE", str(d.get("mode", "—"))),
            ("BATTERY VOLTAGE", f"{float(d.get('voltageV', 0.0) or 0.0):.2f} V"),
            ("TEMPERATURE", f"{float(d.get('tempC', 0.0) or 0.0):.1f} °C"),
            ("CURRENT", f"{float(d.get('currentA', 0.0) or 0.0):.3f} A"),
            ("GAS FIRMWARE AVG", f"{int(d.get('mq2Raw', 0) or 0)} ADC  ·  {d.get('mq2State', 'STANDBY')}"),
            ("RELAY FEEDBACK", "ON" if d.get("relayOn") else "OFF"),
        ]
        title = tk.Frame(win, bg=PANEL, padx=14, pady=10)
        title.pack(fill="x", padx=14, pady=(14, 8))
        tk.Label(title, text="LIVE SYSTEM SNAPSHOT", bg=PANEL, fg=CYAN,
                 font=("Segoe UI", 11, "bold")).pack(anchor="w")

        data_grid = tk.Frame(win, bg=BG)
        data_grid.pack(fill="x", padx=14, pady=2)
        for i, (key, value) in enumerate(snapshot):
            card = tk.Frame(data_grid, bg=CARD, padx=10, pady=8,
                            highlightthickness=1, highlightbackground=BORDER)
            card.grid(row=i // 3, column=i % 3, sticky="nsew", padx=3, pady=3)
            tk.Label(card, text=key, bg=CARD, fg=MUTED,
                     font=("Segoe UI", 7, "bold")).pack(anchor="w")
            tk.Label(card, text=value, bg=CARD, fg=TEXT,
                     font=("Segoe UI", 10, "bold"), wraplength=190).pack(anchor="w", pady=(4, 0))
        for col in range(3):
            data_grid.columnconfigure(col, weight=1)

        tk.Label(win, text="ACTIVE FLAGS", bg=BG, fg=TEXT,
                 font=("Segoe UI", 10, "bold")).pack(anchor="w", padx=17, pady=(10, 4))

        temp = float(d.get("tempC", 0.0) or 0.0)
        voltage = float(d.get("voltageV", 0.0) or 0.0)
        current_norm = float(d.get("currentNormA", 0.0) or 0.0)
        rot = float(d.get("rot", 0.0) or 0.0)
        flags = [
            ("TEMPERATURE WARNING", temp >= TEMP_WARN_C, f"≥ {TEMP_WARN_C:.1f} °C"),
            ("TEMPERATURE CRITICAL", temp >= TEMP_CRIT_C, f"≥ {TEMP_CRIT_C:.1f} °C"),
            ("RAPID TEMPERATURE RISE", rot >= 0.5, "≥ 0.50 °C/s"),
            ("GAS THRESHOLD", bool(d.get("mq2Alert")), f"≥ {GAS_WARN_LEVEL} ADC"),
            ("CASE-FORCE SATURATION", bool(d.get("fsrSat")), "FSR 402 saturation flag"),
            ("OVERCURRENT", float(d.get("currentA", 0.0) or 0.0) >= CURR_OVERCURRENT_A, f"≥ {CURR_OVERCURRENT_A:.2f} A actual current"),
            ("CURRENT ZERO ERROR", bool(d.get("zeroErr")), "ACS712 zero calibration"),
            ("VOLTAGE OUT OF PROFILE", voltage > 0.1 and (voltage < p["low"] or voltage > p["overcharge"]),
             f"low {p['low']:.2f} V · over {p['overcharge']:.2f} V"),
            ("FIRMWARE FAULT BIT", bool(d.get("fault")), "Firmware fault flag"),
        ]
        flags_grid = tk.Frame(win, bg=BG)
        flags_grid.pack(fill="both", expand=True, padx=14, pady=(0, 8))
        for i, (name, active, detail) in enumerate(flags):
            color = RED if active else GREEN
            tile = tk.Frame(flags_grid, bg=CARD, padx=9, pady=7,
                            highlightthickness=1, highlightbackground=color if active else BORDER)
            tile.grid(row=i // 3, column=i % 3, sticky="nsew", padx=3, pady=3)
            tk.Label(tile, text=("● ACTIVE" if active else "● CLEAR"), bg=CARD,
                     fg=color, font=("Segoe UI", 8, "bold")).pack(anchor="w")
            tk.Label(tile, text=name, bg=CARD, fg=TEXT,
                     font=("Segoe UI", 8, "bold"), wraplength=190).pack(anchor="w", pady=(3, 1))
            tk.Label(tile, text=detail, bg=CARD, fg=MUTED,
                     font=("Segoe UI", 7), wraplength=190).pack(anchor="w")
        for col in range(3):
            flags_grid.columnconfigure(col, weight=1)

        footer = tk.Frame(win, bg=BG)
        footer.pack(fill="x", padx=14, pady=(0, 12))
        active_count = sum(1 for _, active, _ in flags if active)
        tk.Label(footer, text=f"{active_count} active flag(s)  ·  {self.active_triggers} trigger(s) counted by dashboard logic",
                 bg=BG, fg=AMBER if active_count else GREEN,
                 font=("Segoe UI", 8, "bold")).pack(side="left")
        self._btn(footer, "CLOSE", TEXT, win.destroy, padx=14, pady=6).pack(side="right")

    def _conn_text_current(self):
        if self.ser and getattr(self.ser, "is_open", False):
            port = self.port_var.get() if hasattr(self, "port_var") else "serial port"
            return f"USB-C: {port}"
        if self.wifi_sock:
            ip = self.wifi_ip_var.get() if hasattr(self, "wifi_ip_var") else "Wi-Fi"
            port = self.wifi_port_var.get() if hasattr(self, "wifi_port_var") else "TCP"
            return f"WiFi: {ip}:{port}"
        if self.sim_after_id:
            return "SIMULATED (demo mode)"
        return "DISCONNECTED"

    def _refresh_ports(self):
        if list_ports and hasattr(self, "port_combo"):
            ports = [p.device for p in list_ports.comports()]
            self.port_combo["values"] = ports
            if ports and not self.port_var.get():
                self.port_var.set(ports[0])

    def _reset_gas_state(self):
        self.gas_first_seen = None
        self.gas_alert_app = False
        self.gas_state = "STANDBY"
        self.gas_filtered = 0
        self.gas_raw_last = 0
        self.gas_saturated = False

    def _stop_all_connections(self):
        self._close_serial(); self._close_wifi()
        if self.sim_after_id is not None:
            try: self.root.after_cancel(self.sim_after_id)
            except Exception: pass
            self.sim_after_id = None

    def _toggle_serial(self):
        if self.ser is not None: self._close_serial(); return
        if serial is None: messagebox.showwarning("pyserial missing", "Run: pip install pyserial"); return
        dev = self.port_var.get()
        if not dev: return
        self._stop_all_connections()
        try: self.ser = serial.Serial(dev, 115200, timeout=0.5)
        except Exception as exc: messagebox.showerror("Serial Error", str(exc)); self.ser = None; return
        self._reset_gas_state(); self.stop_serial_event.clear(); self._update_conn_ui()
        self.reader_thread = threading.Thread(target=self._serial_loop, daemon=True); self.reader_thread.start()

    def _close_serial(self):
        self.stop_serial_event.set()
        if self.ser is not None:
            try: self.ser.close()
            except Exception: pass
            self.ser = None
        self._update_conn_ui()

    def _serial_loop(self):
        while self.running and not self.stop_serial_event.is_set() and self.ser is not None:
            try:
                raw = self.ser.readline()
                if raw:
                    line = raw.decode("utf-8", errors="ignore").strip()
                    if line.startswith("{"): self.root.after(0, self._ingest, json.loads(line))
            except Exception: break

    def _toggle_wifi(self):
        if self.wifi_sock is not None: self._close_wifi(); return
        try: port = int(self.wifi_port_var.get().strip())
        except ValueError: return
        self._stop_all_connections()
        try:
            sock = socket.create_connection((self.wifi_ip_var.get().strip(), port), timeout=3.0)
            sock.settimeout(0.5)
        except Exception as exc: messagebox.showerror("WiFi Error", str(exc)); return
        self._reset_gas_state(); self.stop_wifi_event.clear(); self.wifi_sock = sock; self._update_conn_ui()
        self.wifi_thread = threading.Thread(target=self._wifi_loop, daemon=True); self.wifi_thread.start()

    def _close_wifi(self):
        self.stop_wifi_event.set()
        if self.wifi_sock is not None:
            try: self.wifi_sock.close()
            except Exception: pass
            self.wifi_sock = None
        self._update_conn_ui()

    def _wifi_loop(self):
        buf = b""
        while self.running and not self.stop_wifi_event.is_set() and self.wifi_sock is not None:
            try:
                chunk = self.wifi_sock.recv(1024)
                if not chunk: break
                buf += chunk
                while b"\n" in buf:
                    line_b, buf = buf.split(b"\n", 1)
                    line = line_b.decode("utf-8", errors="ignore").strip()
                    if line.startswith("{"): self.root.after(0, self._ingest, json.loads(line))
            except socket.timeout: continue
            except Exception: break
        try: self.root.after(0, self._close_wifi)
        except Exception: pass

    def _update_conn_ui(self):
        text = self._conn_text_current()
        color = GREEN if ("USB-C" in text or "WiFi" in text) else (CYAN if "SIM" in text else MUTED)
        self.btn_conn.config(text=f"CONNECTION: {text.split(':')[0]}", fg=color)

    def _send_zero(self):
        if self.ser and self.ser.is_open: self.ser.write(b"Z\n"); return
        if self.wifi_sock: self.wifi_sock.sendall(b"Z\n"); return
        self.latest.update({"deltaAdc": 0, "currentA": 0.0, "currentNormA": 0.0, "zeroErr": False})
        self._render_all()

    def _toggle_sim(self):
        if self.sim_after_id is not None:
            self.root.after_cancel(self.sim_after_id); self.sim_after_id = None; return
        self._stop_all_connections(); self._reset_gas_state(); self._sim_step()

    def _sim_step(self):
        self.sim_tick += 1
        charging = (self.sim_tick % 20) >= 4
        fault = charging and (self.sim_tick % 20 == 17)
        p = self.battery_profiles[self.active_profile]
        voltage = p["nominal"] + (1.0 if charging else -0.2) + random.uniform(-0.1, 0.1)
        if fault: voltage = p["overcharge"] + 0.3
        current_a = (0.21 if fault else 0.15) if charging else 0.0
        # Demo telemetry represents the firmware's averaged values, not raw ADC spikes.
        raw_gas = 500 if fault else 95 + (self.sim_tick % 35)
        demo_temp = 25.5 + (self.sim_tick % 8) * 0.4 + (8.5 if fault else 0.0)
        self._ingest({
            "mode": "CHARGING" if charging else "WORKING",
            "tempC": demo_temp,
            "rot": 0.78 if fault else 0.04, "mq2Raw": raw_gas,
            "mq2Alert": raw_gas >= GAS_WARN_LEVEL, "voltageV": round(voltage, 2),
            "currentA": round(current_a, 3), "deltaAdc": (240 if fault else 100) if charging else 0,
            "fsrN": 1.35 + (4.2 if fault else 0.0), "fsrSat": False,
            "relayOn": charging and not fault, "fault": fault, "zeroErr": False,
        })
        self.sim_after_id = self.root.after(1000, self._sim_step)

    def _process_gas(self, raw):
        """Trust the firmware's 10-sample average; do not filter it a second time."""
        try:
            raw = int(float(raw or 0))
        except (TypeError, ValueError, OverflowError):
            raw = 0
        raw = max(0, min(GAS_ADC_MAX, raw))

        now = time.time()
        if self.gas_first_seen is None:
            self.gas_first_seen = now
        warming = (now - self.gas_first_seen) < GAS_WARMUP_SEC
        self.gas_saturated = raw >= GAS_SATURATION_THRESHOLD

        # Firmware v6.9 already averages ten samples. Pass that value through.
        self.gas_filtered = int(raw)
        self.gas_raw_last = int(raw)

        if warming:
            self.gas_alert_app = False
            state = "WARMING"
        else:
            if raw >= GAS_WARN_LEVEL:
                self.gas_alert_app = True
            elif self.gas_alert_app and raw <= GAS_CLEAR_LEVEL:
                self.gas_alert_app = False

            if self.gas_saturated:
                self.gas_alert_app = True
                state = "SATURATED"
            elif self.gas_alert_app:
                state = "ALERT"
            elif raw >= GAS_ELEVATED_LEVEL:
                state = "ELEVATED"
            else:
                state = "CLEAN"

        self.gas_state = state
        return self.gas_filtered, state

    def _active_profile_obj(self):
        return self.battery_profiles[self.active_profile]

    def _count_active_triggers(self, d):
        p = self._active_profile_obj()
        temp, v = float(d.get("tempC", 0.0)), float(d.get("voltageV", 0.0))
        return sum([
            temp >= TEMP_CRIT_C, temp >= TEMP_WARN_C, float(d.get("rot", 0.0)) >= 0.5,
            bool(d.get("mq2Alert")), bool(d.get("fsrSat")),
            float(d.get("currentNormA", 0.0)) >= CURR_OVERCURRENT_A, bool(d.get("zeroErr")),
            v > 0.1 and (v < p["low"] or v > p["overcharge"]),
        ])

    def _ingest(self, obj):
        obj["rot"] = max(0.0, float(obj.get("rot", 0.0) or 0.0))
        obj["currentA"] = max(0.0, float(obj.get("currentA", 0.0) or 0.0))
        obj["currentNormA"] = obj["currentA"] * OVERCURRENT_NORM_FACTOR
        try:
            raw_gas = int(float(obj.get("mq2Raw", 0) or 0))
        except (TypeError, ValueError, OverflowError):
            raw_gas = 0
        raw_gas = max(0, min(GAS_ADC_MAX, raw_gas))
        firmware_gas_alert = bool(obj.get("mq2Alert", obj.get("mq2Alert_fw", False)))
        filtered_gas, gas_state = self._process_gas(raw_gas)
        combined_gas_alert = bool(firmware_gas_alert or self.gas_alert_app)
        if firmware_gas_alert and gas_state not in ("SATURATED",):
            gas_state = "ALERT"
        obj.update({
            "mq2Raw_raw": raw_gas,
            "mq2Raw": filtered_gas,
            "mq2Alert_fw": firmware_gas_alert,
            "mq2Alert": combined_gas_alert,
            "mq2State": gas_state,
        })
        self.latest.update(obj)
        self.active_triggers = self._count_active_triggers(self.latest)
        self.buzzer_would_sound = self.active_triggers >= BUZZER_MIN_TRIGGERS
        v = float(self.latest.get("voltageV", 0.0))
        if v > 0.1:
            self.min_volt = min(self.min_volt, v); self.max_volt = max(self.max_volt, v)
        if self.latest["mode"] == "CHARGING": self.charge_seconds += 1
        active_fault = bool(self.latest["fault"] or self.latest["mq2Alert"] or self.latest["zeroErr"])
        if active_fault and not self.prev_fault: self.warning_events += 1
        self.prev_fault = active_fault
        if self.latest["mode"] == "CHARGING" and not self.latest["relayOn"] and not self._was_relay_energized:
            self.cutoff_events += 1
        self._was_relay_energized = self.latest["relayOn"]
        if self.buzzer_would_sound and not self._prev_buzzer_sound: self._buzzer_fire_count += 1
        self._prev_buzzer_sound = self.buzzer_would_sound
        self.peak_temp = max(self.peak_temp, float(self.latest["tempC"]))
        self.peak_current = max(self.peak_current, abs(float(self.latest["currentA"])))
        self.history.append((float(self.latest["tempC"]), float(self.latest["currentA"]), int(self.latest["mq2Raw"]), v))
        if len(self.history) > 90: self.history.pop(0)
        self._render_all()

    @staticmethod
    def _fmt_time(sec): return f"{sec // 60:02d}:{sec % 60:02d}"

    def _compute_rating(self):
        if self.cutoff_events > 0 or self.warning_events >= 5 or self.peak_temp >= TEMP_CRIT_C:
            return "DEGRADED", RED
        if self.warning_events > 0 or self.peak_temp >= TEMP_WARN_C:
            return "WATCH", AMBER
        return "GOOD", GREEN

    def _update_voltage_labels(self):
        p = self._active_profile_obj()
        self.v_title_lbl.config(text=f"BATTERY VOLTAGE  ·  PROFILE: {p['name']}")
        self.v_range_lbl.config(text=f"low <{p['low']:.2f}V  ·  over >{p['overcharge']:.2f}V")

    def _render_all(self):
        d, p = self.latest, self._active_profile_obj()
        is_charging = d["mode"] == "CHARGING"
        v = float(d.get("voltageV", 0.0))
        temp = float(d.get("tempC", 0.0))
        rot = float(d.get("rot", 0.0))
        curr = float(d.get("currentA", 0.0))
        curr_norm = float(d.get("currentNormA", curr * OVERCURRENT_NORM_FACTOR))

        led_state = {
            "red1": (is_charging and not d.get("relayOn")) or curr_norm >= CURR_OVERCURRENT_A,
            "red2": bool(d.get("mq2Alert") or d.get("fsrSat") or d.get("zeroErr") or temp >= TEMP_CRIT_C),
            "orange1": temp >= TEMP_WARN_C or rot >= 0.5,
            "orange2": (v > 0.1 and (v < p["low"] or v > p["overcharge"])) or bool(d.get("zeroErr")),
            "blue1": bool(d.get("fsrSat")),
        }
        for k, active in led_state.items():
            self.led_mirror[k]["dot"].config(fg=self.led_mirror[k]["color"] if active else "#2a3547")

        faults = []
        if temp >= TEMP_CRIT_C: faults.append(f"TEMP CRIT {temp:.1f}°C")
        elif temp >= TEMP_WARN_C: faults.append(f"TEMP WARN {temp:.1f}°C")
        if rot >= 0.5: faults.append(f"RoT RAPID {rot:.2f}°C/s")
        if d.get("mq2Alert"): faults.append(f"GAS LATCHED ({d.get('mq2Raw',0)} ADC)")
        if d.get("fsrSat"): faults.append("FSR SATURATED")
        if curr_norm >= CURR_OVERCURRENT_A: faults.append(f"OVERCURRENT {curr_norm:.2f}A")
        if d.get("zeroErr"): faults.append("ACS712 ZERO_ERR")
        if v > 0.1 and v < p["low"]: faults.append(f"BATT LOW {v:.2f}V")
        if v > p["overcharge"]: faults.append(f"BATT OVERCHARGE {v:.2f}V")

        if faults:
            color = RED if (d.get("fault") or any(k in " ".join(faults) for k in ("CRIT", "OVERCHARGE", "OVERCURRENT", "SATURATED"))) else AMBER
            self.fault_banner.config(text="⚠  ACTIVE FAULTS  ·  " + "  ·  ".join(faults),
                                     fg=color, bg="#3b0d11" if color == RED else "#3a2507")
        else:
            self.fault_banner.config(text="◉  SYSTEM STATUS: ALL MONITORS NORMAL", fg=GREEN, bg=PANEL)

        self.mode_pill.config(text=f"MODE: {d['mode']}", fg=CYAN if is_charging else TEXT)
        self.relay_pill.config(text=f"RELAY: {'ON' if d['relayOn'] else 'OFF'}", fg=GREEN if d["relayOn"] else MUTED)
        self.chg_pill.config(text=f"CHARGING {self._fmt_time(self.charge_seconds)}")
        tc = self.active_triggers
        self.trigger_pill.config(text=f"FLAGS {tc}/{BUZZER_MIN_TRIGGERS}",
                                 fg=MUTED if tc == 0 else (AMBER if tc < BUZZER_MIN_TRIGGERS else RED))
        self.buzzer_pill.config(text="BUZZER SOUNDING" if self.buzzer_would_sound else "BUZZER SILENT",
                                fg=RED if self.buzzer_would_sound else MUTED)

        if v > 0.1:
            self.v_big_lbl.config(text=f"{v:.2f} V")
            frac = (v - p["critical"]) / max(0.1, (p["overcharge"] - p["critical"]))
            vc, vs = (AMBER, "LOW VOLTAGE") if v < p["low"] else ((RED, "OVERCHARGE") if v > p["overcharge"] else (GREEN, "FULL" if v >= p["full"] else "NOMINAL"))
            self.volt_bar.set(frac, vc); self.v_state_lbl.config(text=vs, fg=vc)
        else:
            self.v_big_lbl.config(text="--.-- V"); self.volt_bar.set(0.0, MUTED); self.v_state_lbl.config(text="NO SIGNAL", fg=MUTED)

        self.c_temp["val"].config(text=f"{temp:.1f} °C"); self.c_temp["bar"].set(temp / 60.0, RED if temp >= TEMP_CRIT_C else (AMBER if temp >= TEMP_WARN_C else CYAN))
        self.c_rot["val"].config(text=f"{rot:.2f} °C/s"); self.c_rot["bar"].set(min(1.0, rot / 1.0), RED if rot >= 0.5 else CYAN)
        fsr = float(d.get("fsrN", 0.0))
        self.c_force["val"].config(text="SAT" if d.get("fsrSat") else f"{fsr:.2f} N"); self.c_force["bar"].set(1.0 if d.get("fsrSat") else fsr / 10.0, RED if d.get("fsrSat") or fsr >= 8.0 else GREEN)
        cur_color = RED if curr_norm >= CURR_OVERCURRENT_A else (GOLD if curr >= 0.02 else TEXT)
        self.c_curr["val"].config(text=f"{curr:.3f} A", fg=cur_color); self.c_curr["bar"].set(min(1.0, curr / 0.25), cur_color)
        self.c_curr["sub"].config(text=f"limit {CURR_OVERCURRENT_A:.2f} A  dADC:{int(d.get('deltaAdc',0))}")

        gas = int(d.get("mq2Raw", 0))
        gas_raw = int(d.get("mq2Raw_raw", gas))
        gas_state = d.get("mq2State", "CLEAN")
        sc = {
            "CLEAN": GREEN, "ELEVATED": AMBER, "ALERT": RED,
            "SATURATED": RED, "WARMING": CYAN, "STANDBY": MUTED,
        }.get(gas_state, MUTED)
        # Dial uses a 0–1000 visual range so firmware's 400-count alert
        # threshold occupies a clearly visible 40% of the instrument.
        g_frac = max(0.0, min(1.0, gas / 1000.0))
        g_text = "--%" if gas_state == "STANDBY" else f"{100.0 * g_frac:.1f}%"
        raw_text = f"FIRMWARE AVG  {gas_raw:,} / {GAS_ADC_MAX:,}"
        self.gas_round.set(
            g_frac, sc, g_text, gas_state,
            alert=bool(d.get("mq2Alert")) or gas_state == "SATURATED",
            raw_text=raw_text,
        )
        self.gas_sub_lbl.config(text=f"FW AVG {gas:,}  •  DIAL RANGE 0–1000", fg=sc)

        rating, color = self._compute_rating()
        self.s_rating.config(text=rating, fg=color)
        self.s_peak_t.config(text="--" if self.peak_temp == -math.inf else f"{self.peak_temp:.1f} °C")
        self.s_peak_c.config(text=f"{self.peak_current:.3f} A")
        self.s_volt_rng.config(text="--" if self.min_volt == math.inf else f"{self.min_volt:.1f}–{self.max_volt:.1f} V")
        self.s_events.config(text=f"{self.warning_events} warn / {self.cutoff_events} cutoff")
        self.s_buzzer.config(text=str(self._buzzer_fire_count))
        self.s_charge.config(text=self._fmt_time(self.charge_seconds))
        self._draw_chart(); self._draw_condition_bar()

    def _draw_chart(self):
        self.canvas.delete("all")
        w, h = max(self.canvas.winfo_width(), 300), max(self.canvas.winfo_height(), 180)
        for frac in (0.25, 0.5, 0.75):
            y = int(h * frac)
            self.canvas.create_line(10, y, w - 10, y, fill="#162033", dash=(3, 4))
        if len(self.history) < 2:
            self.canvas.create_text(w // 2, h // 2, text="Waiting for telemetry stream…", fill=MUTED, font=("Segoe UI", 9))
            return
        for idx, color, max_val in ((0, CYAN, 60.0), (3, GREEN, 16.0), (1, GOLD, 0.25), (2, AMBER, 1000.0)):
            pts = []
            for i, item in enumerate(self.history):
                x = 12 + (i / (len(self.history) - 1)) * (w - 24)
                y = (h - 14) - max(0.0, min(1.0, item[idx] / max_val)) * (h - 28)
                pts.extend((x, y))
            self.canvas.create_line(*pts, fill=color, width=2)

    def _autosave_tick(self):
        if not self.running: return
        if time.time() - self._last_autosave_time >= AUTOSAVE_INTERVAL_SEC and len(self.history) > 3:
            self._last_autosave_time = time.time(); self._save_report(auto=True)
        self.root.after(5000, self._autosave_tick)

    def _load_reports(self):
        if not REPORTS_FILE.exists(): return []
        try: return json.loads(REPORTS_FILE.read_text(encoding="utf-8"))
        except Exception: return []

    def _save_report(self, auto=False):
        rating, _ = self._compute_rating()
        reports = self._load_reports()
        reports.insert(0, {
            "saved_at": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
            "type": "AUTO" if auto else "MANUAL",
            "peak_temp": "0.0" if self.peak_temp == -math.inf else f"{self.peak_temp:.1f}",
            "peak_curr": f"{self.peak_current:.3f}",
            "rating": rating,
        })
        REPORTS_FILE.write_text(json.dumps(reports, indent=2), encoding="utf-8")
        self._render_reports_table()

    def _delete_selected(self):
        sel = self.tree.selection()
        if not sel: return
        idx = self.tree.index(sel[0]); reports = self._load_reports()
        if 0 <= idx < len(reports):
            reports.pop(idx); REPORTS_FILE.write_text(json.dumps(reports, indent=2), encoding="utf-8")
            self._render_reports_table()

    def _export_json(self):
        path = filedialog.asksaveasfilename(defaultextension=".json", filetypes=[("JSON", "*.json")])
        if path: Path(path).write_text(json.dumps(self._load_reports(), indent=2), encoding="utf-8")

    def _export_csv(self):
        path = filedialog.asksaveasfilename(defaultextension=".csv", filetypes=[("CSV", "*.csv")])
        reports = self._load_reports()
        if path and reports:
            with open(path, "w", newline="", encoding="utf-8") as f:
                w = csv.DictWriter(f, fieldnames=reports[0].keys()); w.writeheader(); w.writerows(reports)

    def _render_reports_table(self):
        for row in self.tree.get_children(): self.tree.delete(row)
        for r in self._load_reports():
            self.tree.insert("", "end", values=(
                r.get("saved_at", ""), r.get("type", "MANUAL"),
                r.get("peak_temp", ""), r.get("peak_curr", ""), r.get("rating", "GOOD")))

    def _on_close(self):
        self.running = False; self.stop_serial_event.set(); self.stop_wifi_event.set()
        for attr in ("sim_after_id", "anim_after_id", "_drawer_anim_id"):
            aid = getattr(self, attr, None)
            if aid is not None:
                try: self.root.after_cancel(aid)
                except Exception: pass
        self._close_serial(); self._close_wifi()
        for t in (self.reader_thread, self.wifi_thread):
            if t and t.is_alive(): t.join(timeout=1.0)
        try: self.root.destroy()
        except Exception: pass


def main():
    root = tk.Tk()
    app = BatshieldApp(root)
    root.protocol("WM_DELETE_WINDOW", app._on_close)
    root.mainloop()


if __name__ == "__main__":
    main()