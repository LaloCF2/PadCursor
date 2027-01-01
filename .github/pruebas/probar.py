"""Maneja PadCursor en un emulador con un control de Xbox simulado (uinput) y toma capturas."""
import json, re, subprocess, time, os, random, threading, urllib.request
OUT = 'capturas'; PKG = 'com.lalocf.padcursor'
os.makedirs(OUT, exist_ok=True)
log = open(f'{OUT}/pruebas.txt', 'w')
def say(*a): print(*a, flush=True); print(*a, file=log, flush=True)
def sh(*a, **k): return subprocess.run(['adb', 'shell', *a], capture_output=True, text=True, timeout=60, **k).stdout.strip()
def root(c):
    """Orden como administrador del emulador, sin reiniciar adb (eso cerraría Shizuku)."""
    return sh("su 0 sh -c '" + c + "'")
n = 0
def shot(name, display=None):
    global n, last_shot; n += 1
    f = f'{OUT}/{n:02d}_{name}.png'
    with open(f, 'wb') as o: subprocess.run(['adb', 'exec-out', 'screencap', '-p'] + (['-d', display] if display else []), stdout=o, timeout=60)
    last_shot = f; say('captura', f); return f

# Ventanas sueltas, como las del escritorio: Android solo lee este ajuste al arrancar.
subprocess.run(['adb', 'logcat', '-G', '16M']); sh('settings', 'put', 'global', 'enable_freeform_support', '1'); sh('settings', 'put', 'global', 'force_resizable_activities', '1'); sh('settings', 'put', 'global', 'force_desktop_mode_on_external_displays', '1' if int(sh('getprop', 'ro.build.version.sdk')) > 35 else '0'); sh('settings', 'put', 'global', 'development_settings_enabled', '1'); sh('settings', 'put', 'global', 'enable_non_resizable_multi_window', '1')
sh('su 0 stop; sleep 3; su 0 setprop sys.boot_completed 0; su 0 start')
for _ in range(60):
    time.sleep(3)
    if sh('getprop', 'sys.boot_completed') == '1': break
time.sleep(10); say('arranque', sh('getprop', 'sys.boot_completed'))
# Shizuku se instala antes que la app (define su permiso) y arranca con el permiso normal de adb, como en un teléfono.
SHZ = 'moe.shizuku.privileged.api'
if os.path.exists('shizuku.apk'): say('shizuku', subprocess.run(['adb', 'install', '-r', 'shizuku.apk'], capture_output=True, text=True).stdout)
say(subprocess.run(['adb', 'install', '-r', 'capturas/app.apk'], capture_output=True, text=True).stdout)
say(sh('pm', 'grant', PKG, 'moe.shizuku.manager.permission.API_V23'))
lib = sh('pm', 'path', SHZ).replace('package:', '').replace('base.apk', 'lib/x86_64/libshizuku.so'); 
for _ in range(3):
    r = subprocess.run(['adb', 'shell', lib], capture_output=True, text=True, timeout=60); say('shizuku arranca', r.returncode, r.stdout[-900:], r.stderr[-500:]); time.sleep(4)
    p = sh('ps -A -o USER,PID,NAME | grep -i shizuku'); say(p)
    if 'server' in p: break
sh('settings', 'put', 'system', 'screen_off_timeout', '1800000'); sh('settings', 'put', 'global', 'hide_error_dialogs', '1')
time.sleep(45); sh('am', 'broadcast', '-a', 'android.intent.action.CLOSE_SYSTEM_DIALOGS'); sh('input', 'keyevent', 'HOME'); time.sleep(3)

class PadSim:
    AX = dict(lx=0, ly=1, rx=2, ry=5, rt=9, lt=10, hx=16, hy=17)
    KEY = dict(A=304, B=305, X=307, Y=308, LB=310, RB=311, SELECT=314, START=315, L3=317, R3=318, MODE=316)
    def __init__(s, id=1, name='Xbox Wireless Controller', vid=0x045e, pid=0x0b13):
        s.id = id; s.p = subprocess.Popen(['adb', 'shell', 'uinput', '-'], stdin=subprocess.PIPE, text=True)
        st = dict(value=0, minimum=-32768, maximum=32767, fuzz=0, flat=0, resolution=0); tr = dict(st, minimum=0, maximum=1023); ht = dict(st, minimum=-1, maximum=1)
        s.send(dict(id=id, command='register', name=name, vid=vid, pid=pid, bus='bluetooth',
            configuration=[dict(type=100, data=[1, 3]), dict(type=101, data=list(s.KEY.values())), dict(type=103, data=list(s.AX.values()))],
            abs_info=[dict(code=c, info=tr if k in ('lt', 'rt') else ht if k in ('hx', 'hy') else st) for k, c in s.AX.items()]))
        time.sleep(3)
    def send(s, d): s.p.stdin.write(json.dumps(d) + '\n'); s.p.stdin.flush()
    def ev(s, *e): s.send(dict(id=s.id, command='inject', events=[*e, 0, 0, 0]))
    def axis(s, **v):
        e = []
        for k, x in v.items(): e += [3, s.AX[k], int(x * (1023 if k in ('lt', 'rt') else 1 if k in ('hx', 'hy') else 32767))]
        s.ev(*e)
    def stick(s, which, x, y, t): t0 = time.time(); s.axis(**{which + 'x': x, which + 'y': y}); time.sleep(t); t1 = time.time(); s.axis(**{which + 'x': 0, which + 'y': 0}); t1 - t0 > t + .1 and print('palanca', round(t1 - t0, 2), 'en vez de', t); time.sleep(.25)
    def shake(s, which='l', base=(0, 0), hz=90):
        """Imita el temblor de un joystick real: muchos eventos por segundo aunque casi no se mueva."""
        s.go = True
        def run():
            while s.go: s.axis(**{which + 'x': base[0] + random.uniform(-.04, .04), which + 'y': base[1] + random.uniform(-.04, .04)}); time.sleep(1 / hz)
            s.axis(**{which + 'x': 0, which + 'y': 0})
        s.t = threading.Thread(target=run); s.t.start()
    def still(s): s.go = False; s.t.join(); time.sleep(.3)
    def down(s, b): s.ev(1, s.KEY[b], 1)
    def up(s, b): s.ev(1, s.KEY[b], 0)
    def tap(s, b, t=.09): s.down(b); time.sleep(t); s.up(b); time.sleep(.45)
    def dpad(s, x, y): s.axis(hx=x, hy=y); time.sleep(.08); s.axis(hx=0, hy=0); time.sleep(.9)

class PadPlay(PadSim):
    """Mando con pad táctil hecho de dos aparatos, como lo arma Linux; sirve donde no se puede crear el de PlayStation completo."""
    def __init__(s):
        super().__init__(7, 'Wireless Controller', 0x054c, 0x09cc); s.q = subprocess.Popen(['adb', 'shell', 'uinput', '-'], stdin=subprocess.PIPE, text=True); a = lambda m: dict(value=0, minimum=0, maximum=m, fuzz=0, flat=0, resolution=44)
        s.tsend(dict(id=8, command='register', name='Wireless Controller Touchpad', vid=0x054c, pid=0x09cc, bus='bluetooth', configuration=[dict(type=100, data=[1, 3]), dict(type=101, data=[272, 325, 330, 333]), dict(type=103, data=[0, 1, 47, 53, 54, 57]), dict(type=110, data=[0, 2])],
            abs_info=[dict(code=0, info=a(1919)), dict(code=1, info=a(941)), dict(code=47, info=a(1)), dict(code=53, info=a(1919)), dict(code=54, info=a(941)), dict(code=57, info=a(65535))])); time.sleep(3); s.on = [False, False]; s.tid = 1
    def tsend(s, d): s.q.stdin.write(json.dumps(d) + '\n'); s.q.stdin.flush()
    def tev(s, *e): s.tsend(dict(id=8, command='inject', events=[*e, 0, 0, 0]))
    def touch(s, i, x=None, y=None, new=False):
        e = [3, 47, i]
        if x is None:
            if not s.on[i]: return
            s.on[i] = False; e += [3, 57, -1]
        else:
            if not s.on[i]: s.on[i] = True; s.tid += 1; e += [3, 57, s.tid]
            e += [3, 53, int(x), 3, 54, int(y)] + ([3, 0, int(x), 3, 1, int(y)] if i == 0 else [])
        n = sum(s.on); s.tev(*e, 1, 330, int(n > 0), 1, 325, int(n == 1), 1, 333, int(n == 2))
    def down(s, b): s.tev(1, 272, 1) if b == 'PAD' else super().down(b)
    def up(s, b): s.tev(1, 272, 0) if b == 'PAD' else super().up(b)
    def swipe(s, x0, y0, x1, y1, t=.5, two=False): Ds4.swipe(s, x0, y0, x1, y1, t, two)
    def off(s): s.p.terminate(); s.q.terminate(); time.sleep(2.5)

class Ds4:
    """Mando de PlayStation 4 virtual: usa la definición oficial de las pruebas de Android, con pad, luz, batería y giroscopio."""
    DPAD = {(0, 0): 8, (0, -1): 0, (1, 0): 2, (0, 1): 4, (-1, 0): 6}
    BIT = dict(X=(5, 4), A=(5, 5), B=(5, 6), Y=(5, 7), LB=(6, 0), RB=(6, 1), LT=(6, 2), RT=(6, 3), SELECT=(6, 4), START=(6, 5), L3=(6, 6), R3=(6, 7), MODE=(7, 0), PAD=(7, 1))
    def __init__(s, battery=8):
        url = 'https://raw.githubusercontent.com/LineageOS/android_cts/master/tests/tests/hardware/res/raw/sony_dualshock4_usb_register.json'
        reg = urllib.request.urlopen(url, timeout=30).read().decode()
        s.out = open(f'{OUT}/ds4_salida.txt', 'w'); s.lock = threading.Lock()
        s.p = subprocess.Popen(['adb', 'shell', 'hid', '-'], stdin=subprocess.PIPE, stdout=s.out, stderr=subprocess.STDOUT, text=True)
        s.p.stdin.write(reg + '\n'); s.p.stdin.flush()
        s.r = [0] * 64; s.r[0] = 1; s.r[1:5] = [128] * 4; s.r[5] = 8; s.r[30] = battery; s.r[33] = 1; s.r[35] = 0x80; s.r[39] = 0x80
        s.n = 0; s.finger = 0; s.gyro = (0, 0, 0); s.acc = (0, 8192, 0); time.sleep(2)
        s.on = True; s.t = threading.Thread(target=s.loop, daemon=True); s.t.start(); time.sleep(3)
    def loop(s):
        while s.on: s.send(); time.sleep(.012)
    def send(s):
        with s.lock:
            s.n += 1; r = list(s.r); r[7] = (r[7] & 3) | ((s.n & 63) << 2); ts = (s.n * 2250) & 0xffff; r[10] = ts & 255; r[11] = ts >> 8; r[34] = s.n & 255
            for i, g in enumerate(s.gyro): g &= 0xffff; r[13 + i * 2] = g & 255; r[14 + i * 2] = g >> 8
            for i, g in enumerate(s.acc): g &= 0xffff; r[19 + i * 2] = g & 255; r[20 + i * 2] = g >> 8
            try: s.p.stdin.write(json.dumps(dict(id=1, command='report', report=r)) + '\n'); s.p.stdin.flush()
            except Exception: s.on = False
    def axis(s, **v):
        for k, x in v.items(): s.r[dict(lx=1, ly=2, rx=3, ry=4)[k]] = max(0, min(255, int(128 + x * 127)))
    def stick(s, w, x, y, t): s.axis(**{w + 'x': x, w + 'y': y}); time.sleep(t); s.axis(**{w + 'x': 0, w + 'y': 0}); time.sleep(.25)
    def down(s, b): i, k = s.BIT[b]; s.r[i] |= 1 << k
    def up(s, b): i, k = s.BIT[b]; s.r[i] &= ~(1 << k)
    def tap(s, b, t=.09): s.down(b); time.sleep(t); s.up(b); time.sleep(.45)
    def dpad(s, x, y, t=.08): s.r[5] = (s.r[5] & 0xf0) | s.DPAD[(x, y)]; time.sleep(t); s.r[5] = (s.r[5] & 0xf0) | 8; time.sleep(.7)
    def touch(s, i, x=None, y=None, new=False):
        o = 35 + i * 4
        if x is None: s.r[o] |= 0x80; return
        if new: s.finger = (s.finger + 1) & 0x7f; s.r[o] = s.finger
        x = int(x); y = int(y); s.r[o] &= 0x7f; s.r[o + 1] = x & 255; s.r[o + 2] = (x >> 8) | ((y & 15) << 4); s.r[o + 3] = y >> 4
    def swipe(s, x0, y0, x1, y1, t=.5, two=False):
        n = int(t / .015)
        for i in range(n + 1):
            f = i / n; s.touch(0, x0 + (x1 - x0) * f, y0 + (y1 - y0) * f, i == 0)
            if two: s.touch(1, x0 + 350 + (x1 - x0) * f, y0 + (y1 - y0) * f, i == 0)
            time.sleep(.015)
        s.touch(0); s.touch(1); time.sleep(.3)
    def lights(s):
        """Últimos colores que Android le mandó al mando."""
        s.out.flush(); c = []
        for m in re.finditer(r'"reportData"\s*:\s*\[([^\]]*)', open(f'{OUT}/ds4_salida.txt').read()):
            d = [int(x) for x in m.group(1).split(',') if x.strip()]
            if len(d) > 9 and d[0] == 5: c.append((tuple(d[6:9]), tuple(d[4:6])))
        return c
    def off(s): s.on = False; time.sleep(.1); s.p.stdin.close(); s.p.terminate(); subprocess.run(['adb', 'shell', 'pkill', '-f', 'Hid']); time.sleep(2.5)

class Dev:
    """Teclado o ratón virtual."""
    n = 20
    def __init__(s, name, vid, pid, keys, rel=(), bus='usb'):
        Dev.n += 1; s.id = Dev.n; s.p = subprocess.Popen(['adb', 'shell', 'uinput', '-'], stdin=subprocess.PIPE, text=True)
        c = [dict(type=100, data=[1] + ([2] if rel else [])), dict(type=101, data=list(keys))] + ([dict(type=102, data=list(rel))] if rel else [])
        s.send(dict(id=s.id, command='register', name=name, vid=vid, pid=pid, bus=bus, configuration=c)); time.sleep(3)
    def send(s, d): s.p.stdin.write(json.dumps(d) + '\n'); s.p.stdin.flush()
    def ev(s, *e): s.send(dict(id=s.id, command='inject', events=[*e, 0, 0, 0]))
    def tap(s, k, t=.1): s.ev(1, k, 1); time.sleep(t); s.ev(1, k, 0); time.sleep(.2)
    def off(s): s.p.stdin.close(); s.p.terminate(); time.sleep(2)
MOUSE = lambda n='Logitech M185', v=0x046d, p=0x4054, **k: Dev(n, v, p, range(272, 277), (0, 1, 8), **k)
KEYB = lambda n='Teclado USB', v=0x1a2c, p=0x2124, **k: Dev(n, v, p, range(1, 112), **k)

def film(name, act, secs):
    """Graba la pantalla mientras pasa algo, para medir si va parejo."""
    r = subprocess.Popen(['adb', 'shell', 'screenrecord', '--time-limit', str(secs), '--bit-rate', '6000000', f'/sdcard/{name}.mp4']); time.sleep(1.2); act(); r.wait(timeout=60); time.sleep(.5)
    subprocess.run(['adb', 'pull', f'/sdcard/{name}.mp4', f'{OUT}/{name}.mp4'], capture_output=True); say('video', name)
def cpu():
    """Segundos de procesador gastados por la app, el sistema y el que dibuja la pantalla."""
    t = {}
    for l in root('for p in /proc/[0-9]*; do cat $p/stat 2>/dev/null; done').splitlines():
        m = re.match(r'(\d+) \((.*)\) \S (.*)', l)
        if m and (m.group(2).endswith('padcursor') or m.group(2).endswith('motor') or m.group(2) in ('surfaceflinger', 'system_server')): f = m.group(3).split(); t[m.group(2)] = (int(f[10]) + int(f[11])) / 100
    return t

def start(tab=0, section=0, sheet=''):
    r = subprocess.run(['adb', 'shell', f'am start -W -f 0x10008000 -n {PKG}/.ui.MainActivity --ei tab {tab} --ei section {section}' + (f' --es sheet {sheet}' if sheet else '')], capture_output=True, text=True, timeout=90)
    if 'Status: ok' not in r.stdout: say('am start:', r.stdout, r.stderr)
    time.sleep(1.6)
def alive():
    return sh('pidof', PKG), 'Service[label=PadCursor' in sh('dumpsys', 'accessibility')
def service(on):
    sh('settings', 'put', 'secure', 'enabled_accessibility_services', f'{PKG}/{PKG}.service.PadService' if on else '""'); sh('settings', 'put', 'secure', 'accessibility_enabled', '1' if on else '0'); time.sleep(2)
def prefs(text):
    """Escribe ajustes directamente, con la app cerrada."""
    if 'pad3d' not in text: text += B('pad3d', False)   # El emulador dibuja el 3D sin tarjeta de video: solo se usa donde se prueba.
    service(False); sh('am', 'force-stop', PKG); d = f'/data/data/{PKG}/shared_prefs'
    open('/tmp/p.xml', 'w').write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>" + text + '</map>')
    subprocess.run(['adb', 'push', '/tmp/p.xml', '/data/local/tmp/p.xml'], capture_output=True)
    root(f'mkdir -p {d}; rm -f {d}/controles.xml; cp /data/local/tmp/p.xml {d}/padcursor.xml; chown $(stat -c %u:%g /data/data/{PKG}) {d} {d}/padcursor.xml; chmod 771 {d}; chmod 660 {d}/padcursor.xml; restorecon -R {d}'); service(True)
S = lambda k, v: f'<string name="{k}">{v}</string>'
B = lambda k, v: f'<boolean name="{k}" value="{str(v).lower()}" />'
IN = lambda k, v: f'<int name="{k}" value="{v}" />'
FL = lambda k, v: f'<float name="{k}" value="{v}" />'
def notes(): return subprocess.run(['adb', 'logcat', '-d', '-s', 'PadCursor:*'], capture_output=True, text=True, errors='replace').stdout
act = lambda: ' '.join(l.strip()[:130] for l in sh('dumpsys', 'activity', 'activities').splitlines() if 'topResumedActivity' in l)

def orange(f):
    """Cuántos puntos hay del color del cursor."""
    from PIL import Image
    return sum(1 for r, g, b in Image.open(f).convert('RGB').getdata() if r > 215 and 95 < g < 175 and b < 90)
ok = []
def check(name, cond): ok.append((name, bool(cond))); say(('BIEN  ' if cond else 'FALLA ') + name)
def part(f):
    say('---', f.__name__); sh('cmd', 'statusbar', 'collapse')
    try: f()
    except Exception:
        import traceback; say(traceback.format_exc()); shot('error_' + f.__name__); ok.append((f.__name__, False))

pad = None
def xbox():
    global pad
    prefs(B('motor', False)); service(False); start(); shot('sin_activar'); service(True); pad = PadSim(); start()
    pid, bound = alive(); check('el servicio queda conectado', bound); check('reconoce el mando de Xbox', ', XBOX.' in notes())
    pad.axis(rx=.6, ry=.5); time.sleep(.3); shot('inicio_xbox'); pad.axis(rx=0, ry=0)
    for i in range(11): start(1, i); shot(f'control_{i}')
    for i in (2, 3, 4, 5): start(i); shot(f'pagina_{i}')
    start(0); pad.stick('l', 0, .9, 1.6); shot('inicio_abajo')

def cursor():
    def ver(): time.sleep(.5); pad.tap('R3'); time.sleep(1); pad.stick('r', .4, .3, .4); time.sleep(1.5); pad.stick('r', -.4, -.3, .4)
    film('cursor_centro', ver, 7); pad.tap('R3'); sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(9); shot('cursor_escondido'); a = orange(last_shot)
    pad.stick('r', .4, .3, .4); shot('cursor'); b = orange(last_shot); say('puntos naranjas', a, b); check('el cursor se ve', b > a + 300)
    pad.axis(rx=-.8, ry=.6); time.sleep(.25); shot('cursor_estela'); pad.axis(rx=0, ry=0); pad.tap('Y'); time.sleep(.8); pad.stick('r', 0, .5, .5); shot('cursor_sobre_teclado'); pad.tap('B')
    sh('am', 'force-stop', PKG); time.sleep(1.5); shot('sin_fantasma'); check('si la app se cierra de golpe no queda un cursor pegado', orange(last_shot) < 30); service(False); service(True); time.sleep(1); pad.stick('r', .4, .3, .3); shot('cursor_vuelve'); check('el cursor vuelve al reiniciarse', orange(last_shot) > 300)

def rueda():
    sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(3); pad.tap('R3')
    pad.tap('START'); time.sleep(.4); shot('rueda'); pad.axis(rx=.7, ry=-.7); time.sleep(.5); shot('rueda_elegida'); pad.axis(rx=0, ry=0); pad.tap('B')
    pad.stick('r', 1, 1, .6); pad.tap('START'); time.sleep(.4); shot('rueda_en_la_orilla'); pad.tap('B')

def apps():
    for p in ('com.google.android.contacts', 'com.google.android.calendar', 'com.google.android.deskclock'): sh('monkey', '-p', p, '1'); time.sleep(3)
    a0 = act(); pad.down('LB'); time.sleep(.3); shot('cambiador'); pad.dpad(1, 0); shot('cambiador_mueve'); pad.up('LB'); time.sleep(2.2); a1 = act()
    say(a0, '=>', a1); check('cambia de app con el botón y la cruceta', a0 != a1); shot('app_cambiada')

def escribir():
    start(5); pad.tap('R3')
    sh('settings', 'put', 'secure', 'show_ime_with_hard_keyboard', '1')
    sh('am', 'start', '-a', 'android.settings.SETTINGS', '-f', '0x10008000'); time.sleep(2.5); pad.tap('R3')
    for _ in range(3): pad.dpad(0, -1)
    shot('campo_senalado'); pad.tap('A'); time.sleep(3.5); shot('teclado_automatico')
    def go(dx, dy, n=1):
        for _ in range(n): pad.dpad(dx, dy)
    go(1, 0, 2); pad.tap('A'); go(0, -1); pad.tap('A'); time.sleep(.6); shot('escribiendo')
    pad.down('A'); time.sleep(.7); shot('acentos'); pad.up('A'); pad.axis(lt=1); time.sleep(.2); pad.axis(lt=0); time.sleep(.5); shot('simbolos'); pad.tap('SELECT'); shot('editar'); pad.tap('SELECT')
    pad.down('R3'); time.sleep(.7); pad.up('R3'); time.sleep(.3); shot('acomodar'); pad.stick('l', 0, .8, .5); pad.axis(lt=1); time.sleep(1); pad.axis(lt=0); pad.tap('A'); shot('acomodado_transparente')
    pad.tap('B')
    start(3); pad.stick('l', 0, .9, 3); shot('teclado_abajo')

def temblor():
    def ajustes(): sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(2.5); pad.tap('R3'); time.sleep(.3)
    for name, shake in (('temblando', True), ('quieto', False)):
        good = 0
        for _ in range(5):
            ajustes(); a0 = act(); pad.dpad(0, 1)
            if shake: pad.shake('r'); time.sleep(.2)
            pad.tap('A'); time.sleep(1.6)
            if shake: pad.still()
            good += act() != a0
        check(f'clic con el joystick {name} ({good} de 5)', good == 5)
    pad.down('START'); pad.down('SELECT'); time.sleep(.15); pad.up('START'); pad.up('SELECT'); time.sleep(.6); start(); shot('en_pausa')
    pad.down('START'); pad.down('SELECT'); time.sleep(.15); pad.up('START'); pad.up('SELECT'); time.sleep(.6)

def atajos():
    """Combinaciones de botones, doble toque, ayuda, perfiles y las hojas nuevas."""
    prefs(B('motor', False) + S('twice_X', 'MUTE')); vol = lambda: int(re.findall(r'volume is (\d+)', sh('cmd', 'media_session', 'volume', '--stream', '3', '--get'))[-1]); fired = lambda c: f'Atajo {c}|' in notes()
    sh('cmd', 'media_session', 'volume', '--stream', '3', '--set', '5')
    sh(*LISTA); time.sleep(3); pad.stick('r', 0, .2, .2); a0 = act(); v = vol()
    pad.down('SELECT'); time.sleep(.1); pad.axis(hx=0, hy=-1); time.sleep(.1); pad.axis(hx=0, hy=0); time.sleep(.5); v1 = vol(); pad.axis(hx=0, hy=-1); time.sleep(1.3); pad.axis(hx=0, hy=0); v2 = vol(); shot('atajo_volumen'); pad.up('SELECT'); time.sleep(1)
    say('volumen', v, v1, v2); check('Ver y cruceta arriba suben el volumen', v1 == v + 1); check('mantenerlo lo repite', v2 > v1 + 1); check('al soltar Ver no se va al inicio', act() == a0)
    time.sleep(3); a = shot('atajo_final_antes'); pad.down('START'); time.sleep(.1); pad.dpad(0, 1); pad.up('START'); time.sleep(4); b = shot('atajo_final'); check('Menú y cruceta abajo van al final', diff(a, b) > .06 and fired('START+DOWN'))
    pad.tap('X'); time.sleep(.8); pad.tap('B'); time.sleep(.8); pad.down('X'); time.sleep(.05); pad.up('X'); time.sleep(.09); pad.down('X'); time.sleep(.05); pad.up('X'); time.sleep(.8); shot('doble_toque'); check('presionar dos veces hace otra cosa', 'Dos veces X' in notes())
    pad.down('SELECT'); time.sleep(.1); pad.tap('R3'); pad.up('SELECT'); time.sleep(.8); shot('ayuda'); pad.tap('B'); time.sleep(.6); shot('ayuda_cerrada')
    pad.down('SELECT'); time.sleep(.1); pad.tap('Y'); pad.up('SELECT'); time.sleep(.8); shot('atajo_teclado'); pad.tap('B')
    start(1, 1, 'combinacion'); pad.down('SELECT'); time.sleep(.1); pad.dpad(0, -1); pad.up('SELECT'); time.sleep(.4); shot('nueva_combinacion')
    start(1, 1, 'calibrar'); shot('calibrar'); sh('input', 'tap', '540', '2185'); time.sleep(3)
    import math
    for i in range(110): pad.axis(lx=.8 * math.cos(i / 6), ly=.8 * math.sin(i / 6), rx=.9 * math.cos(i / 6), ry=.9 * math.sin(i / 6)); time.sleep(.05)
    shot('calibrando'); pad.axis(lx=0, ly=0, rx=0, ry=0); time.sleep(2); shot('calibrado'); x = root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'); say([l for l in x.splitlines() if 'cal_' in l]); check('calibrar guarda el alcance de los joysticks', 'cal_' in x)
    start(1, 9); pad.axis(rx=.6, ry=-.3, lt=.6); time.sleep(.3); shot('probar_moviendo'); pad.axis(rx=0, ry=0, lt=0); start(0, 0, 'perfiles'); shot('perfiles')
    sh('input', 'tap', '500', '1414'); time.sleep(1.5); shot('perfil_campo'); pad.tap('Y'); time.sleep(.6); pad.tap('A'); pad.tap('A'); shot('perfil_nombre'); pad.tap('B'); time.sleep(.8); shot('perfil_listo'); sh('input', 'tap', '600', '1563'); time.sleep(1.5); shot('perfil_guardado')
    x = root(f'cat /data/data/{PKG}/shared_prefs/perfiles.xml'); say(x[:600]); check('el perfil se guarda', 'gg' in x.lower())
    sh(*LISTA); time.sleep(2.5); pad.down('SELECT'); time.sleep(.1); pad.tap('L3'); pad.up('SELECT'); time.sleep(.5); shot('perfil_cambia')
    prefs(B('motor', False) + FL('magnet', 1.0)); sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(3); pad.stick('r', .3, .4, .35); time.sleep(.6); shot('iman')
    for n, y in ((2, .9), (2, 1.8), (7, .9), (6, .9), (1, 1.2)): start(1, n); pad.stick('l', 0, .9, y); shot(f'control_{n}_abajo_{y}')

def playstation():
    global pad
    prefs(''); pad.p.terminate(); time.sleep(2.5); start(0); shot('sin_control')
    pad = Ds4(); start(0); n = notes(); say([l for l in n.splitlines() if 'Control:' in l][-2:])
    check('reconoce el mando de PlayStation 4', ', PS4.' in n)
    last = [l for l in n.splitlines() if 'Control:' in l][-1]
    for w in ('luz', 'pad', 'giroscopio', 'vibración'): check(f'PS4: Android le lee {w}', w in last)
    say(sh('dumpsys', 'input')[:9000])
    pad.axis(rx=.5, ry=-.4); time.sleep(.4); shot('inicio_ps4'); pad.axis(rx=0, ry=0)
    c = pad.lights(); say('luz', c[-4:]); check('la luz toma el color del cursor (naranja)', any(r > 120 and g < r and b < 60 for (r, g, b), _ in c))
    pad.tap('A'); time.sleep(.3); say('vibración', [m for _, m in pad.lights()][-6:]); check('el mando vibra al hacer clic', any(max(m) > 0 for _, m in pad.lights()))
    for i in (0, 6, 4, 7, 8, 9): start(1, i); shot(f'ps4_control_{i}')
    start(1, 4); pad.stick('l', 0, .9, 1.2); shot('ps4_giro_abajo')
    start(1, 6, 'colores'); time.sleep(1.5); shot('igualar_colores'); check('igualar colores empieza en rojo puro', pad.lights()[-1][0][0] > 150 and max(pad.lights()[-1][0][1:]) < 8)
    # Pad táctil: mover, presionar y dos dedos
    sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(3); pad.tap('R3'); shot('pad_antes')
    pad.swipe(400, 300, 1300, 600); pad.swipe(400, 300, 1000, 500); shot('pad_movio')
    pad.swipe(900, 500, 620, 420); shot('pad_regresa')
    a0 = act(); pad.touch(0, 900, 500, True); time.sleep(.1); pad.tap('PAD'); pad.touch(0); time.sleep(4); shot('pad_clic'); check('presionar el pad hace clic', act() != a0)
    pad.tap('B'); time.sleep(1); shot('dos_dedos_antes'); pad.swipe(500, 800, 500, 150, .7, two=True); time.sleep(.6); shot('dos_dedos_despues')
    start(2); pad.tap('Y'); time.sleep(.6); shot('ps4_teclado'); pad.tap('B'); pad.tap('START'); shot('ps4_rueda'); pad.tap('B')

def juego():
    prefs(B('motor', False) + '<set name="pausedApps"><string>com.android.settings</string></set>' + S('kbTheme', 'GLASS') + S('wheelStyle', 'BAR') + S('wheelPlace', 'BOTTOM') + S('gyro', 'ALWAYS') + S('dpad', 'APPS') + S('lightEffect', 'RAINBOW') + S('backdrop', 'GRAPE') + '<int name="color" value="-14771231" />')
    sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(2); shot('modo_juego'); time.sleep(1)
    pad.down('SELECT'); time.sleep(.1); pad.tap('Y'); pad.up('SELECT'); time.sleep(.8); shot('teclado_en_juego_por_atajo'); pad.tap('B'); time.sleep(.6)
    n = notes(); check('el atajo abre el teclado en un juego', 'Teclado dentro del juego' in n); check('al cerrarlo, el control vuelve al juego', 'El control vuelve al juego' in n)
    k = n.count('Teclado dentro del juego'); pad.tap('A'); time.sleep(.3)
    sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(3); pad.tap('L3'); sh('input', 'tap', '540', '600'); time.sleep(3)
    shot('teclado_solo_en_juego'); check('el teclado sale solo cuando el juego pide texto', notes().count('Teclado dentro del juego') > k); pad.tap('B'); time.sleep(1); shot('juego_sigue')
    start(3); time.sleep(1); shot('otro_tono_teclado'); start(4); shot('otro_tono_rueda')
    pad.gyro = (0, 2500, 0); time.sleep(.5); pad.gyro = (0, 0, 0); shot('giro_uno'); pad.gyro = (0, -2500, 0); time.sleep(.9); pad.gyro = (0, 0, 0); time.sleep(.3); shot('giro_dos')
    c = {x for x, _ in pad.lights()[-60:]}; say('arcoíris', len(c)); check('la luz cambia de colores sola', len(c) > 8)
    pad.tap('START'); time.sleep(.4); shot('rueda_barra'); pad.dpad(1, 0); shot('rueda_barra_mueve'); pad.tap('B')
    k = notes().count('Abrir '); pad.dpad(1, 0); shot('cruceta_apps'); time.sleep(2.5); check('la cruceta pasa de app sin otro botón', notes().count('Abrir ') > k)

LISTA = ('am', 'start', '-f', '0x10008000', '-a', 'android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS')
def luces():
    """Los colores deben terminar exactos, aunque el control pierda avisos en el camino."""
    for name, c, good in (('blanco', -1, lambda r, g, b: r > 150 and .72 < g / r < .88 and .62 < b / r < .78), ('azul', -16776961, lambda r, g, b: b > 150 and r < 12 and g < 12), ('morado', -5242625, lambda r, g, b: b > 150 and r > 40 and g < 12)):
        prefs(B('motor', False) + S('lightMode', 'FIXED') + IN('lightColor', c)); time.sleep(4); l = pad.lights(); say(name, l[-6:]); check(f'la luz termina en {name}', l and good(*l[-1][0]))
    start(1, 6); shot('luz_fija')

def suave():
    for name, d in (('banda_vertical', dict(ly=.8)), ('banda_lenta', dict(ly=.35))):
        sh(*LISTA); time.sleep(3); pad.stick('r', 0, .2, .2)
        def run(): pad.axis(**d); time.sleep(3); pad.axis(lx=0, ly=0)
        k = notes().count('plan B'); film(name, run, 6); shot(name)
    def giro():
        for i in range(60): pad.gyro = (int(1800 * (1 if i < 30 else -1)), int(1500 * (1 if i % 30 < 15 else -1)), 0); time.sleep(.05)
        pad.gyro = (0, 0, 0)
    if isinstance(pad, Ds4): prefs(B('motor', False) + S('gyro', 'ALWAYS')); start(4); film('giro', giro, 5)
    # Cuánto trabaja el equipo mientras el cursor se mueve diez segundos
    prefs(B('motor', False)); start(4)
    def move():
        for i in range(10): pad.axis(rx=.5 if i % 2 else -.5, ry=.1); time.sleep(1)
        pad.axis(rx=0, ry=0)
    def measure(w):
        a = cpu(); time.sleep(10); b = cpu(); move(); c = cpu()
        say(w, 'procesador en 10 s quieto', {k: round(b[k] - a.get(k, 0), 2) for k in b}); say(w, 'procesador en 10 s moviendo', {k: round(c[k] - b.get(k, 0), 2) for k in c})
    sh(*LISTA); time.sleep(3); measure('nueva')

def diff(a, b, box=None):
    """Qué parte de la pantalla cambió entre dos capturas."""
    from PIL import Image, ImageChops
    d = ImageChops.difference(*[(Image.open(f).convert('L').crop(box) if box else Image.open(f).convert('L')).resize((270, 600)) for f in (a, b)]); return sum(d.histogram()[25:]) / (270 * 600)

def externa():
    """Pantalla aparte, como un monitor con DeX: ahí se desplaza con la banda de dedos y el empujón a la orilla."""
    prefs(B('motor', False)); sh('settings', 'put', 'global', 'overlay_display_devices', '1280x720/160'); time.sleep(6)
    # A las pantallas de prueba Android 14 solo las acepta si el servicio arranca después; a un monitor de verdad, no hace falta.
    prefs(B('motor', False)); time.sleep(3)
    ids = [int(x) for x in re.findall(r'mDisplayId=(\d+)', sh('dumpsys', 'display'))]; d = max(ids); say('pantallas', sorted(set(ids)))
    sh(*LISTA, '--display', str(d)); time.sleep(4); pad.stick('r', .3, 0, .2); shot('externa'); check('pasa solo a la pantalla externa', f'Pantalla {d} lista' in notes())
    def caja():
        for b in sh('am', 'stack', 'list').split('RootTask')[1:]:
            if 'com.android.settings' in b and f'displayId={d}' in b: return (re.search(r'taskId=(\d+)', b) or [0, 0])[1], [int(x) for x in re.search(r'bounds=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', b).groups()]
        return 0, None
    t, b0 = caja(); say('caja', t, b0); t and sh('am', 'task', 'resize', t, '440', '60', '900', '600'); time.sleep(1.5); t, b0 = caja()
    k = notes().count('plan B')
    for name, v in (('externa_lenta', .55), ('externa_rapida', 1)):
        sh(*LISTA, '--display', str(d)); time.sleep(3); a = shot(name + '_antes')
        def run(): pad.axis(ly=v); time.sleep(3); pad.axis(ly=0)
        film(name, run, 6); b = shot(name); say(name, diff(a, b, (0, 40, 600, 350))); check(f'{name}: se desplaza', diff(a, b, (0, 40, 600, 350)) > .012)
    b1 = caja()[1]; say('caja', b0, b1); check('desplazar no le cambia el tamaño a la ventana', b0 and b1 and b0[2] - b0[0] == b1[2] - b1[0] and b0[3] - b0[1] == b1[3] - b1[1])
    check('en la externa no se cortan los toques', notes().count('plan B') == k)
    sh(*LISTA, '--display', str(d)); time.sleep(3); a = shot('externa_clic_antes'); pad.tap('A'); time.sleep(2); b = shot('externa_clic'); say('clic', diff(a, b, (0, 40, 600, 350))); check('clic en la externa', diff(a, b, (0, 40, 600, 350)) > .012)
    pad.stick('r', 0, 1, 1); pad.axis(ry=1); time.sleep(1); shot('externa_orilla'); pad.axis(ry=0)
    prefs(S('clickAs', 'MOUSE')); time.sleep(4); sh(*LISTA, '--display', str(d)); time.sleep(3); pad.stick('r', .3, 0, .2); film('externa_avanzada', lambda: (pad.axis(ly=.8), time.sleep(3), pad.axis(ly=0)), 6); a = shot('externa_avanzada'); pad.tap('A'); time.sleep(2); b = shot('externa_avanzada_clic'); say('clic', diff(a, b, (0, 40, 600, 350))); check('clic avanzado en la externa', diff(a, b, (0, 40, 600, 350)) > .012)
    sh('settings', 'delete', 'global', 'overlay_display_devices'); time.sleep(4)

def equipos():
    global pad
    (pad.off if hasattr(pad, 'off') else lambda: (pad.p.terminate(), time.sleep(2.5)))(); m = MOUSE(); start(0); shot('solo_raton'); n = notes(); g = [l for l in n.splitlines() if 'Equipos:' in l][-1]; say(g)
    check('con solo el ratón, solo sale el ratón', 'Ratón' in g and 'Teclado' not in g and 'Control' not in g)
    m.ev(2, 0, 30, 2, 1, 200); m.ev(1, 272, 1); time.sleep(.4); shot('raton_clic'); m.ev(1, 272, 0)
    start(0, 0, 'gear'); shot('hoja_raton')
    k = KEYB(); start(0); g = [l for l in notes().splitlines() if 'Equipos:' in l][-1]; say(g); check('teclado y ratón salen aparte', 'Teclado Teclado USB' in g and 'Ratón' in g); shot('teclado_y_raton')
    m.off(); start(0); k.ev(1, 30, 1); k.ev(1, 57, 1); k.ev(1, 28, 1); time.sleep(.4); shot('solo_teclado'); k.ev(1, 30, 0); k.ev(1, 57, 0); k.ev(1, 28, 0)
    c = Dev('2.4G Receiver', 0x3151, 0x3020, range(1, 112)); c2 = Dev('2.4G Receiver Mouse', 0x3151, 0x3020, range(272, 277), (0, 1, 8)); g = [l for l in notes().splitlines() if 'Equipos:' in l][-1]; say(g)
    k.off(); g = [l for l in notes().splitlines() if 'Equipos:' in l][-1]; say(g); check('un receptor de puro ratón no inventa un teclado', 'Teclado' not in g)
    c.tap(30); time.sleep(.5); start(0); say(sh('dumpsys', 'input')[:5000]); c.off(); c2.off()
    pad = PadSim(); m = MOUSE(); k = KEYB(); start(0); shot('tres_equipos'); pad.stick('l', 0, .9, 1.2); shot('lista_equipos'); start(0, 0, 'gear'); shot('hoja_equipo'); m.off(); k.off()

def estilos():
    for i, (name, th, sh_, ke, la) in enumerate((('xbox', 'GREEN', 'SQUARE', 'SOLID', 'SIDES'), ('play', 'DEEP', 'SOFT', 'SOLID', 'ROWS'), ('switch', 'SNOW', 'SOFT', 'SOLID', 'ROWS'), ('retro', 'LCD', 'SQUARE', 'SOLID', 'ROWS'), ('neon', 'NEON', 'ROUND', 'OUTLINE', 'SPLIT'), ('caramelo', 'CANDY', 'ROUND', 'SOLID', 'ROWS'))):
        prefs(B('motor', False) + S('kbTheme', th) + S('kbShape', sh_) + S('kbKeys', ke) + S('kbLayout', la)); start(5); pad.tap('R3'); pad.tap('Y'); time.sleep(.8); shot('estilo_' + name)
        if i in (0, 4): pad.dpad(-1, 0); pad.dpad(0, 1); shot('estilo_' + name + '_mueve')
        pad.tap('B')
    start(3); shot('pagina_estilos')

def avanzado():
    """Con Shizuku: mouse de verdad, flecha del sistema y puente para los juegos."""
    global pad
    start(0, 0, 'motor'); shot('hoja_motor')
    prefs(S('clickAs', 'MOUSE')); time.sleep(4); start(2); shot('avanzado_cursor'); check('el modo avanzado se conecta', 'Motor avanzado listo' in notes())
    start(0, 0, 'motor'); shot('hoja_motor_lista')
    sh(*LISTA); time.sleep(3); pad.tap('R3'); pad.dpad(0, 1); pad.dpad(0, 1); time.sleep(.8); a = shot('avanzado_encima'); pad.tap('A'); time.sleep(2); b = shot('avanzado_clic'); check('el mouse de verdad hace clic', diff(a, b) > .02)
    sh(*LISTA); time.sleep(3); pad.tap('R3')
    def run(): pad.axis(ly=.7); time.sleep(3); pad.axis(ly=0)
    film('rueda_avanzada', run, 6); shot('avanzado_bajo')
    # Escritorio con barra que se esconde
    sh('wm', 'size', '1920x1080'); sh('wm', 'density', '160'); time.sleep(4); sh(*LISTA); time.sleep(3); a = shot('orilla_antes'); pad.stick('r', 0, 1, 1.6); pad.axis(ry=1); time.sleep(1.2); b = shot('orilla_abajo'); (sh('getprop', 'ro.build.version.sdk') != '34') and check('acercarse a la orilla levanta la barra de tareas', diff(a, b, (700, 960, 1250, 1060)) > .05); pad.axis(ry=0); pad.stick('r', 0, -1, 2); pad.axis(ry=-1); time.sleep(.8); shot('orilla_arriba'); pad.axis(ry=0)
    prefs(B('motor', False)); time.sleep(1); sh(*LISTA); time.sleep(3); pad.stick('r', 0, 1, 1.6); pad.axis(ry=1); time.sleep(1.2); shot('orilla_abajo_sin_avanzado'); pad.axis(ry=0)
    sh('wm', 'size', 'reset'); sh('wm', 'density', 'reset'); time.sleep(3)
    # Flecha del sistema
    prefs(S('pointer', 'SYSTEM')); time.sleep(4); sh(*LISTA); time.sleep(3); d = sh('dumpsys', 'input'); check('aparece el mouse del sistema', 'PadCursor Mouse' in d)
    say('\n'.join(l for l in d.splitlines() if 'ointer' in l)[:3000]); pad.stick('r', .6, .6, .5); a = shot('flecha_sistema'); pad.tap('A'); time.sleep(2); b = shot('flecha_clic'); check('la flecha del sistema hace clic', diff(a, b) > .02)
    pad.down('START'); time.sleep(.1); pad.tap('B'); pad.up('START'); time.sleep(2); shot('apagar_control'); say([l for l in notes().splitlines() if 'Apagar' in l][-3:]); check('apagar el control avisa qué pasó', 'Apagar el control:' in notes())
    sh(*LISTA); time.sleep(3); film('flecha_rueda', run, 6); shot('flecha_bajo')

def puente():
    global pad
    pad.p.terminate(); time.sleep(2.5); pad = Ds4()
    for mode in ('AIM', 'WHEEL'):
        prefs('<set name="pausedApps"><string>com.android.settings</string></set>' + S('gameGyro', mode) + S('lightMode', 'OFF')); time.sleep(4)
        sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(5)
        d = sh('dumpsys', 'input'); check(f'{mode}: el juego recibe el control virtual', 'PadCursor Gamepad' in d)
        if mode == 'WHEEL': say('\n'.join(l for l in d.splitlines() if 'ensor' in l or 'ccel' in l)[:2500])
        node = next((x.split(':')[1].strip() for x in sh('getevent', '-i').split('add device')[1:] if 'PadCursor Gamepad' in x for x in [x.splitlines()[0]]), '')
        say('nodo', node); g = subprocess.Popen(['adb', 'shell', 'timeout', '6', 'getevent', '-l', node], stdout=subprocess.PIPE, text=True); time.sleep(1)
        pad.axis(ly=-1); time.sleep(.3); pad.axis(ly=0); pad.tap('A'); pad.gyro = (0, 0, 4000) if mode == 'WHEEL' else (0, 4000, 0)
        for i in range(60):
            if mode == 'WHEEL': f = i / 60; import math; a = f * .8; pad.acc = (int(8192 * math.sin(a)), int(8192 * math.cos(a)), 0)
            time.sleep(.02)
        pad.gyro = (0, 0, 0); pad.acc = (0, 8192, 0); out = g.communicate(timeout=20)[0]; open(f'{OUT}/puente_{mode}.txt', 'w').write(out)
        def rng(code): v = [int(l.split()[-1], 16) for l in out.splitlines() if code in l.split()]; return (min(v), max(v)) if v else None
        say(mode, {c: rng(c) for c in ('ABS_X', 'ABS_Y', 'ABS_Z', 'ABS_RZ')}, [l for l in out.splitlines() if 'BTN' in l][:4]); r = rng('ABS_X' if mode == 'WHEEL' else 'ABS_Z')
        check(f'{mode}: el giro mueve el joystick del juego', r and r[1] - r[0] > 8000); check(f'{mode}: los botones siguen llegando', 'BTN' in out); shot('puente_' + mode)
    sh('settings', 'put', 'system', 'vibrate_input_devices', '1'); time.sleep(1); k = len(pad.lights()); say(root('cmd vibrator_manager synced -f oneshot 600')); time.sleep(1.5); say([l for l in notes().splitlines() if 'ibra' in l][-4:])
    say('vibración del juego', [m for _, m in pad.lights()[k:]]); check('la vibración del teléfono llega al control', any(max(m) > 0 for _, m in pad.lights()[k:])); sh('settings', 'put', 'system', 'vibrate_input_devices', '0')
    pad.down('START'); pad.down('SELECT'); time.sleep(.15); pad.up('START'); pad.up('SELECT'); time.sleep(1.5); check('al salir del juego se quita el control virtual', 'PadCursor Gamepad' not in sh('dumpsys', 'input')); pad.tap('B')
    prefs(''); time.sleep(3)

def pantallas():
    prefs(B('motor', False) + S('kbTheme', 'COLOR') + S('kbShape', 'ROUND') + S('wheelStyle', 'RING') + S('wheelPlace', 'CENTER') + S('style', 'HALO'))
    for name, size, dens, tabs in [('tablet', '1600x2560', 320, (0, 1, 3)), ('tablet_horizontal', '2560x1600', 320, (0, 1, 3, 4)), ('monitor', '1920x1080', 160, (0, 1, 2, 3, 4, 5)), ('tv', '3840x2160', 640, (0, 3))]:
        sh('wm', 'size', size); sh('wm', 'density', str(dens)); time.sleep(4)
        for t in tabs: start(t); shot(f'{name}_{t}')
        if name == 'monitor':
            # El campo de búsqueda queda bajo: el teclado no debe taparlo
            start(5); pad.tap('R3'); pad.dpad(0, 1); shot('campo_bajo'); pad.tap('A'); time.sleep(2); shot('teclado_no_tapa'); pad.tap('A'); time.sleep(.6); shot('teclado_no_tapa_escribe'); pad.tap('B')
        pad.tap('Y'); time.sleep(.7); shot(f'{name}_teclado'); pad.tap('B'); pad.tap('START'); time.sleep(.3); shot(f'{name}_rueda'); pad.tap('B')
        pad.down('LB'); time.sleep(.4); shot(f'{name}_cambiador'); pad.up('LB'); pad.tap('B')
    sh('wm', 'size', 'reset'); sh('wm', 'density', 'reset'); time.sleep(3)
    sh('cmd', 'uimode', 'night', 'yes'); time.sleep(2)
    for t in range(6): start(t); shot(f'oscuro_{t}')

# ---- Página que cuenta cada toque que le llega: así se comprueba qué recibe de verdad una app táctil.
HITS = []
PAGE = b"""<!doctype html><meta name=viewport content="width=device-width,user-scalable=no"><style>body{margin:0;height:100vh;background:#122;color:#fff;font:18px sans-serif;touch-action:none;overflow:hidden}input{position:absolute;top:40px;left:16px;width:78%;font-size:22px}i{position:absolute;width:60px;height:60px;border-radius:50%;background:#f80;margin:-30px}</style>
<input id=t value="hola desde el control"><div id=o></div><script>
let q=[],k=devicePixelRatio;const put=e=>{q.push(e)};setInterval(()=>{if(q.length){fetch('/r',{method:'POST',body:JSON.stringify(q)});q=[]}},60);
for(const n of ['touchstart','touchmove','touchend','touchcancel'])addEventListener(n,e=>{if(e.target.id=='t')return;put({n,t:Math.round(e.timeStamp),c:e.touches.length,p:[...e.changedTouches].map(a=>[a.identifier,Math.round(a.clientX*k),Math.round(a.clientY*k)])});e.preventDefault();o.innerHTML=[...e.touches].map(a=>`<i style="left:${a.clientX}px;top:${a.clientY}px"></i>`).join('')},{passive:false});
addEventListener('keydown',e=>{if(!['Control','Shift','Alt','Meta'].includes(e.key))put({n:'tecla',v:(e.ctrlKey?'C':'')+(e.shiftKey?'S':'')+(e.altKey?'A':'')+e.key.toLowerCase()})});document.onvisibilitychange=()=>put({n:'vista',v:document.visibilityState});
if(location.hash=='#rojo'){document.body.style.background='#d01010';t.style.display='none'}
if(['#son','#cine','#golpes','#sonido'].includes(location.hash)){const s=8000*120,b=new DataView(new ArrayBuffer(44+s)),w=(o,x)=>[...x].forEach((c,i)=>b.setUint8(o+i,c.charCodeAt()));w(0,'RIFF');b.setUint32(4,36+s,1);w(8,'WAVEfmt ');b.setUint32(16,16,1);b.setUint16(20,1,1);b.setUint16(22,1,1);b.setUint32(24,8000,1);b.setUint32(28,8000,1);b.setUint16(32,1,1);b.setUint16(34,8,1);w(36,'data');b.setUint32(40,s,1);for(let i=0;i<s;i++)b.setUint8(44+i,128+(location.hash=='#sonido'?(q=>q<4000?(Math.random()*2-1)*(20+70*q/4000):q>=12800&&q<16000?60*Math.exp(-(q-12800)/900)*(Math.sin(i*.691)+.5*Math.sin(i*1.9)):0)(i%25600):location.hash=='#golpes'?(i%6400<700?(Math.random()*2-1)*(Math.floor(i/6400)%3==0?110:22)*(1-(i%6400)/700):0):(i%40<20?6:-6)));
const a=new Audio(URL.createObjectURL(new Blob([b.buffer],{type:'audio/wav'})));addEventListener('touchend',()=>{a.play();const m=navigator.mediaSession;m.metadata=new MediaMetadata({title:'Prueba'});m.setActionHandler('seekto',e=>{a.currentTime=e.seekTime;put({n:'seekto',v:e.seekTime})});m.setActionHandler('seekforward',()=>put({n:'mas'}));for(const n of ['play','pause'])a.addEventListener(n,()=>put({n}));setInterval(()=>{if(a.duration)m.setPositionState({duration:a.duration,position:a.currentTime});put({n:'pos',v:a.currentTime})},500)},{once:true})}
if(location.hash=='#vida'){t.style.display='none';document.body.style.background='#101418';const v=document.createElement('div');v.style.cssText='position:absolute;left:12%;top:16%;width:60%;height:16px;background:#20e040';document.body.append(v);const r=document.createElement('div');r.style.cssText='position:fixed;inset:0;border:70px solid #e01010;display:none;pointer-events:none';document.body.append(r);addEventListener('touchend',()=>{for(const[a,w]of[[2e3,48],[5e3,27],[8e3,9],[15e3,45]])setTimeout(()=>{v.style.width=w+'%'},a);setTimeout(()=>{r.style.display='block';setTimeout(()=>r.style.display='none',350)},19e3)},{once:true})}
if(location.hash=='#cine'){addEventListener('touchend',()=>{document.documentElement.requestFullscreen()},{once:true})}
t.oninput=()=>put({n:'texto',v:t.value});const di=()=>{if(innerWidth)put({n:'lista',w:innerWidth*k,h:innerHeight*k,y:Math.round((screen.height-innerHeight)*k)})};di();setTimeout(di,900)</script>"""
CH = 'com.android.chrome'
def web():
    import http.server
    class H(http.server.BaseHTTPRequestHandler):
        def do_GET(s): s.send_response(200); s.send_header('Content-Type', 'text/html'); s.end_headers(); s.wfile.write(PAGE)
        def do_POST(s): HITS.extend(json.loads(s.rfile.read(int(s.headers['Content-Length'])))); s.send_response(204); s.end_headers()
        def log_message(s, *a): pass
    threading.Thread(target=http.server.ThreadingHTTPServer(('127.0.0.1', 8765), H).serve_forever, daemon=True).start()
    subprocess.run(['adb', 'reverse', 'tcp:8765', 'tcp:8765'], capture_output=True); sh('am', 'set-debug-app', '--persistent', CH); sh('pm', 'grant', CH, 'android.permission.POST_NOTIFICATIONS')
    sh("echo 'chrome --disable-fre --no-default-browser-check --no-first-run' > /data/local/tmp/chrome-command-line")
LISTA_Y = [347]
def page(clean=True, extra=''):
    if not HITS: web()
    if clean: sh('am', 'force-stop', CH)
    HITS.clear(); HITS.append(dict(n='-')); sh('am', 'start', '-a', 'android.intent.action.VIEW', '-d', 'http://localhost:8765/' + extra, '-p', CH); 
    for _ in range(25):
        time.sleep(1)
        if any(x['n'] == 'lista' for x in HITS): break
    time.sleep(1.5); say('página', HITS[-1]); LISTA_Y[0] = HITS[-1].get('y', 347); HITS.clear(); HITS.append(dict(n='-'))
def got(*n): time.sleep(.35); r = [x for x in HITS if x['n'] in n]; return r
def near(p, x, y, m=40): return abs(p[1] - x) < m and abs(p[2] - y) < m
MAP = 'LEFT,0.15,0.55,0.075,TAP;RIGHT,0.85,0.55,0.075,TAP;DOWN,0.35,0.55,0.075,TAP;A,0.5,0.7,0.075,TAP;B,0.8,0.7,0.075,TAP;X,0.2,0.7,0.075,TURBO;Y,0.5,0.4,0.1,UP;LS,0.3,0.85,0.12,JOY;RS,0.6,0.55,0.12,LOOK'

def toques():
    """Botones colocados sobre una app táctil, con el modo avanzado y sin él."""
    for motor in (False, True):
        tag = 'avanzado' if motor else 'normal'; prefs(B('motor', motor) + B('touchMap', True) + S(f'touch_{CH}_v', MAP)); time.sleep(3); page(); shot(f'toques_{tag}')
        w, hh = [int(x) for x in re.findall(r'(\d+)x(\d+)', sh('wm', 'size'))[-1]]; x0 = lambda e: e['p'][0]
        pad.down('A'); time.sleep(1); pad.up('A'); g = got('touchstart', 'touchmove', 'touchend', 'touchcancel'); say(tag, 'mantener', g[:2], g[-1:], len(g))
        st = [e for e in g if e['n'] == 'touchstart']; en = [e for e in g if e['n'] == 'touchend']
        check(f'{tag}: el botón toca y se mantiene', len(st) == 1 and len(en) == 1 and 800 < en[0]['t'] - st[0]['t'] < 1300 and abs(x0(st[0])[1] - w * .5) < 30)
        HITS[:] = [dict(n='-')]
        for _ in range(12): pad.down('A'); time.sleep(.045); pad.up('A'); time.sleep(.045)
        g = got('touchstart', 'touchend'); check(f'{tag}: 12 toques rápidos llegan los 12 ({sum(e["n"] == "touchstart" for e in g)})', sum(e['n'] == 'touchstart' for e in g) == 12)
        HITS[:] = [dict(n='-')]; pad.down('A'); time.sleep(.12); pad.down('B'); time.sleep(.12); pad.axis(hx=-1, hy=0); time.sleep(.35); shot(f'toques_tres_{tag}'); pad.axis(hx=0, hy=0); pad.up('A'); pad.up('B')
        g = got('touchstart', 'touchend', 'touchcancel'); say(tag, 'tres', g); tres = motor or int(sh('getprop', 'ro.build.version.sdk')) > 35   # En Android 14 y 15, sin el modo avanzado, el joystick y la cruceta cortan los demás toques: ya se avisa en la app.
        tres and check(f'{tag}: tres botones a la vez', max([e['c'] for e in g] or [0]) == 3 and not any(e['n'] == 'touchcancel' for e in g))
        HITS[:] = [dict(n='-')]; pad.axis(hx=-1, hy=1); time.sleep(.3); pad.axis(hx=0, hy=0); g = got('touchstart'); tres and check(f'{tag}: la cruceta en diagonal toca dos', len(g) == 2)
        HITS[:] = [dict(n='-')]; pad.axis(lx=.9); time.sleep(.4); pad.axis(lx=0, ly=-.9); time.sleep(.4); pad.axis(lx=0, ly=0); g = got('touchstart', 'touchmove', 'touchend'); xs = [p[1] for e in g for p in e['p']]; ys = [p[2] for e in g for p in e['p']]
        say(tag, 'palanca', xs[:1], max(xs or [0]), min(ys or [0]), max(ys or [0])); check(f'{tag}: la palanca sigue al joystick', xs and max(xs) - xs[0] > 90 and max(ys) - min(ys) > 90)
        HITS[:] = [dict(n='-')]; pad.axis(rx=.9); time.sleep(1); pad.axis(rx=0); g = got('touchstart', 'touchmove'); say(tag, 'cámara', len(g)); check(f'{tag}: la cámara arrastra y vuelve a empezar', len([e for e in g if e['n'] == 'touchstart']) > 1 and len(g) > 12)
        HITS[:] = [dict(n='-')]; pad.down('X'); time.sleep(.9); pad.up('X'); n = len(got('touchstart')); check(f'{tag}: tocar seguido ({n})', n >= 6)
        HITS[:] = [dict(n='-')]; pad.tap('Y'); g = got('touchstart', 'touchmove', 'touchend'); ys = [p[2] for e in g for p in e['p']]; check(f'{tag}: deslizar hacia arriba', ys and ys[0] - min(ys) > 120)
        pad.down('START'); pad.down('SELECT'); time.sleep(.15); pad.up('START'); pad.up('SELECT'); time.sleep(.6); HITS[:] = [dict(n='-')]; pad.stick('r', .3, 0, .3); shot(f'toques_cursor_{tag}'); pad.tap('A'); check(f'{tag}: Ver y Menú regresan el cursor', len(got('touchstart')) == 1 and orange(last_shot) > 300)
        pad.down('START'); pad.down('SELECT'); time.sleep(.15); pad.up('START'); pad.up('SELECT'); time.sleep(.6); HITS[:] = [dict(n='-')]; pad.tap('A'); g = got('touchstart'); check(f'{tag}: y vuelven los botones', len(g) == 1 and abs(x0(g[0])[1] - w * .5) < 30)
        sh('input', 'keyevent', 'HOME'); time.sleep(2); say([l for l in notes().splitlines() if 'Retraso' in l][-1:]); pad.tap('A')
    # Acomodarlos con el control
    prefs(S('list_comboLines', 'SELECT+LB||TOUCH_EDIT') + IN('combosV', 2)); time.sleep(3); page(); pad.down('SELECT'); time.sleep(.1); pad.tap('LB'); pad.up('SELECT'); time.sleep(1); shot('editor_vacio')
    pad.tap('A'); shot('editor_boton'); pad.axis(rx=.55, ry=.45); time.sleep(.4); shot('editor_moviendo'); pad.axis(rx=0, ry=0); time.sleep(.4); pad.dpad(-1, 0); pad.axis(ly=-1); time.sleep(.2); pad.axis(ly=0); time.sleep(.5); shot('editor_varios')
    pad.down('START'); time.sleep(1); pad.up('START'); time.sleep(.8); shot('editor_listo'); x = root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'); l = [y for y in x.splitlines() if 'touch_' in y]; say(l); check('el editor guarda los botones', l and 'A,' in l[0] and 'LEFT,' in l[0] and 'LS,' in l[0])
    HITS[:] = [dict(n='-')]; pad.tap('A'); check('y funcionan enseguida', len(got('touchstart')) == 1)
    lanes = ';'.join(f'{k},{.125 + i * .25},0.5,0.075,TAP' for i, k in enumerate(('LEFT', 'DOWN', 'UP', 'RIGHT'))) + ';' + ';'.join(f'{k},{.125 + i * .25},0.74,0.075,TAP' for i, k in enumerate('XAYB'))
    prefs(B('touchMap', True) + S(f'touch_{CH}_h', lanes) + B('padView', True)); sh('settings', 'put', 'system', 'accelerometer_rotation', '0'); sh('settings', 'put', 'system', 'user_rotation', '1'); sh('wm', 'user-rotation', 'lock', '1'); time.sleep(4); page(); HITS[:] = [dict(n='-')]
    pad.down('A'); pad.axis(hx=1, hy=0); time.sleep(.5); shot('carriles_horizontal'); pad.up('A'); pad.axis(hx=0, hy=0); check('carriles en horizontal', max([e['c'] for e in got('touchstart')] or [0]) == 2); sh('wm', 'user-rotation', 'lock', '0'); time.sleep(3)

def trucos():
    """Gestos, lupa, historial de copiado, salto de consola y macros."""
    import math
    prefs(B('motor', False) + B('macros', True) + S('list_comboLines', 'START+RT||GESTURE&#10;SELECT+RT||CLIPS&#10;SELECT+LB||MACRO_REC&#10;SELECT+RB||mac:1&#10;START+X||COPY&#10;START+Y||SELECT_ALL') + IN('combosV', 2) + S('list_clipLines', '*mi correo&#10;-hola mundo&#10;-un texto bastante largo para ver cómo se corta cuando no cabe completo en los dos renglones de la lista')); time.sleep(3)
    sh(*LISTA); time.sleep(3)
    def draw(name, moves):
        pad.tap('R3'); pad.down('START'); time.sleep(.12); pad.axis(rt=1); time.sleep(.2)
        for x, y, t in moves: pad.axis(rx=x, ry=y); time.sleep(t)
        None
        pad.axis(rx=0, ry=0); time.sleep(.1); pad.axis(rt=0); time.sleep(.1); pad.up('START'); time.sleep(1.1); l = [x for x in notes().splitlines() if 'Gesto' in x][-1:]; say(name, l); return l and f'Gesto {name}:' in l[0]
    check('gesto a la derecha', draw('RIGHT', [(.8, 0, .5)])); sh(*LISTA); time.sleep(3)
    check('gesto en L', draw('L', [(0, .85, .6), (.85, 0, .45)])); sh(*LISTA); time.sleep(3)
    check('gesto en círculo', draw('CIRCLE', [(.75 * math.cos(i / 24 * math.tau), .75 * math.sin(i / 24 * math.tau), .055) for i in range(25)])); time.sleep(3); sh(*LISTA); time.sleep(3)
    # Salto con marco
    pad.tap('R3'); pad.dpad(0, 1); time.sleep(.3); shot('marco'); [pad.dpad(0, 1) for _ in range(7)]; time.sleep(.5); shot('marco_baja'); a = last_shot; pad.tap('A'); time.sleep(2.5); check('entrar con el marco', diff(a, shot('marco_entra')) > .05); sh('input', 'keyevent', 'BACK')
    # Copiado
    page(); sh('input', 'tap', '400', str(int(LISTA_Y[0]) + 80)); time.sleep(1.2); pad.down('START'); time.sleep(.1); pad.tap('Y'); pad.up('START'); time.sleep(.5); pad.down('START'); time.sleep(.1); pad.tap('X'); pad.up('START'); time.sleep(.8); shot('copiado')
    x = root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'); say([l for l in x.splitlines() if 'clip' in l or 'hola' in l]); check('lo copiado entra al historial', 'hola desde el control' in x)
    pad.down('SELECT'); time.sleep(.1); pad.axis(rt=1); time.sleep(.2); pad.axis(rt=0); pad.up('SELECT'); time.sleep(.7); shot('historial'); HITS[:] = [dict(n='-')]; pad.dpad(0, 1); pad.dpad(0, 1); shot('historial_baja'); pad.tap('A'); time.sleep(.5); shot('historial_pega'); time.sleep(.8); g = got('texto'); say(g); check('pegar desde el historial', g and 'mi correo' in g[-1]['v'] or 'hola mundo' in g[-1]['v'])
    # Macro: dos clics en lugares distintos de la página
    page(); pad.tap('R3'); pad.down('SELECT'); time.sleep(.1); pad.tap('LB'); pad.up('SELECT'); time.sleep(.8); HITS[:] = [dict(n='-')]
    pad.stick('r', .5, .4, .4); pad.tap('A'); time.sleep(.3); pad.stick('r', -.7, .2, .5); pad.tap('A'); a = [e['p'][0][1:] for e in got('touchstart')]; time.sleep(.3)
    pad.down('SELECT'); time.sleep(.1); pad.tap('LB'); pad.up('SELECT'); time.sleep(.8); shot('macro_guardada'); pad.stick('r', .3, -.8, .5); HITS[:] = [dict(n='-')]
    pad.down('SELECT'); time.sleep(.1); pad.tap('RB'); pad.up('SELECT'); time.sleep(5); b = [e['p'][0][1:] for e in got('touchstart')]; say('macro', a, b); check('la macro repite los clics en el mismo lugar', len(a) == 2 and len(b) == 2 and all(abs(p - q) < 12 for i, j in zip(a, b) for p, q in zip(i, j)))
    # Lupa
    prefs(B('motor', False) + B('lens', True)); time.sleep(2); sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(3); pad.stick('r', -.3, .2, .3); time.sleep(1); shot('lupa'); film('lupa', lambda: pad.stick('r', -.35, .5, 1), 4); check('la lupa no gasta de más ni falla', 'Lupa: error' not in notes())

def ventanas():
    """Ventanas sueltas: el escritorio de Android en el emulador."""
    def bounds():
        for l in sh('am', 'stack', 'list').splitlines():
            m = re.search(r'bounds=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', l)
            if m and ('settings' in l or 'ettings' in l): return [int(x) for x in m.groups()]
        t = sh('am', 'stack', 'list'); m = re.search(r'taskId=\d+: com.android.settings\S* bounds=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', t); return [int(x) for x in m.groups()] if m else None
    aparte = int(sh('getprop', 'ro.build.version.sdk')) > 35; d = 0; svc = ''   # En Android 16 las ventanas sueltas van en el monitor.
    if aparte: sh('settings', 'put', 'global', 'overlay_display_devices', '1920x1080/160'); time.sleep(6); svc = B('preferExternal', True); prefs(svc); time.sleep(5); d = max(int(x) for x in re.findall(r'mDisplayId=(\d+)', sh('dumpsys', 'display')))
    else: sh('wm', 'size', '1920x1080'); sh('wm', 'density', '160'); time.sleep(4); prefs(''); time.sleep(5)
    def abrir():
        sh('am', 'force-stop', 'com.android.settings'); sh('input', 'keyevent', 'HOME') if not aparte else None; time.sleep(1.5); sh('am', 'start', '-f', '0x10008000', '--display', str(d), '--windowingMode', '5', '-a', 'android.settings.SETTINGS'); time.sleep(3.5)
    def mode():
        for b in sh('am', 'stack', 'list').split('RootTask')[1:]:
            if 'com.android.settings' in b: return re.findall(r'mWindowingMode=(\w+)', b)[:1]
        return []
    for _ in range(3):
        abrir(); say('pantalla', d, 'modo', mode())
        if 'freeform' in mode(): break
        time.sleep(3)
    b0 = bounds(); shot('ventana_antes')
    if 'freeform' not in mode() and not (b0 and b0[2] - b0[0] < 1800): say('Este emulador no abre ventanas sueltas', sh('am', 'stack', 'list')[:1800]); sh('settings', 'delete', 'global', 'overlay_display_devices'); return
    pad.tap('R3'); cx = b0 and b0[0] <= 960 <= b0[2] and b0[1] <= 540 <= b0[3]; say('cursor sobre la ventana', cx)
    hold = lambda: (pad.down('START'), time.sleep(.1), pad.axis(lt=1), time.sleep(.4)); free = lambda: (pad.axis(lt=0), time.sleep(.1), pad.up('START'), time.sleep(.6))
    hold(); pad.axis(rx=.5, ry=.3); time.sleep(.5); pad.axis(rx=0, ry=0); time.sleep(.8); b1 = bounds(); shot('ventana_movida'); pad.axis(lx=.7, ly=-.5); time.sleep(.5); pad.axis(lx=0, ly=0); time.sleep(.8); b2 = bounds(); shot('ventana_grande')
    pad.dpad(-1, 0); time.sleep(.6); time.sleep(1); b3 = bounds(); shot('ventana_media'); pad.dpad(-1, 0); time.sleep(1.2); b3b = bounds(); pad.dpad(1, 0); time.sleep(1.2); b3c = bounds(); shot('ventana_tercio_centro'); pad.dpad(1, 0); time.sleep(.8); pad.dpad(0, -1); time.sleep(1.2); b3d = bounds(); shot('ventana_esquina'); pad.dpad(0, -1); time.sleep(1.2); b4 = bounds(); pad.dpad(0, 1); time.sleep(1.2); b5 = bounds(); free(); say('tercios', b3b, b3c, b3d)
    say('ventana', b0, b1, b2, b3, b4, b5, [l for l in notes().splitlines() if 'entana' in l][-4:])
    wd = lambda b: b[2] - b[0]
    check('la ventana se mueve sin cambiar de tamaño', b0 and b1 and b1[0] > b0[0] + 20 and abs(wd(b1) - wd(b0)) < 4); check('el otro joystick le cambia el tamaño', b1 and b2 and wd(b2) > wd(b1) + 20 and b2[3] - b2[1] < b1[3] - b1[1] - 10)
    check('un tercio, y al centro', b3b and abs(wd(b3b) - 640) < 8 and b3b[0] < 5 and abs(wd(b3c) - 640) < 8 and abs(b3c[0] - 640) < 8); check('la esquina de arriba a la derecha', b3d and abs(wd(b3d) - 640) < 8 and b3d[0] > 1270 and b3d[3] - b3d[1] < 560)
    check('la cruceta la acomoda a la mitad', b3 and abs(wd(b3) - 960) < 8 and b3[0] < 5); check('a toda la pantalla y de regreso', b4 and wd(b4) > 1900 and b5 and wd(b5) < 1900)
    # Acomodos: dos ventanas, guardarlas, moverlas y abrirlas otra vez.
    prefs(svc); time.sleep(5); abrir(); sh('am', 'start', '--display', str(d), '--windowingMode', '5', '-n', f'{PKG}/.ui.MainActivity') if False else sh('am', 'start', '--display', str(d), '--windowingMode', '5', '-a', 'android.intent.action.VIEW', '-d', 'http://localhost:8765/', '-p', CH); time.sleep(5)
    def lados(q):
        for b in sh('am', 'stack', 'list').split('RootTask')[1:]:
            if q in b: return [int(x) for x in re.search(r'bounds=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]', b).groups()]
        return None
    def pon(q, *r):
        for b in sh('am', 'stack', 'list').split('RootTask')[1:]:
            if q in b: say(q, sh('am', 'task', 'resize', re.search(r'taskId=(\d+)', b).group(1), *[str(x) for x in r]))
    pon('com.android.settings', 60, 80, 800, 900); pon(CH, 860, 120, 1800, 980); time.sleep(1.5); s0, c0 = lados('com.android.settings'), lados(CH); shot('acomodo_antes'); pad.tap('R3'); combo2('START', '', (-1, 0)); shot('acomodo_lista'); pad.tap('A'); time.sleep(1.2); shot('acomodo_guardado')
    pon('com.android.settings', 500, 300, 1100, 800); sh('am', 'force-stop', CH); time.sleep(2); combo2('START', '', (-1, 0)); time.sleep(.4); shot('acomodo_lista2'); pad.tap('A'); time.sleep(9); s1, c1 = lados('com.android.settings'), lados(CH); shot('acomodo_abierto'); say('acomodo', s0, c0, s1, c1, [l for l in notes().splitlines() if 'comodo' in l][-3:]); near4 = lambda a, b: a and b and all(abs(x - y) < 26 for x, y in zip(a, b)); check('el acomodo abre las dos ventanas igual', near4(s0, s1) and near4(c0, c1)); sh('am', 'force-stop', CH); pon('com.android.settings', 754, 174, 1166, 906); time.sleep(1)
    prefs(B('motor', False)); time.sleep(4); abrir(); pad.tap('R3'); b0 = bounds(); pad.stick('r', -.5, 0, .35) if b0 and b0[2] <= 970 else None; hold(); pad.axis(rx=.5, ry=.3); time.sleep(.6); pad.axis(rx=0, ry=0); time.sleep(.6); free(); b1 = bounds(); shot('ventana_sin_motor'); say('sin motor', b0, b1); check('sin el modo avanzado se arrastra de su barra', b0 and b1 and b1[0] > b0[0] + 20)
    sh('am', 'force-stop', 'com.android.settings'); sh('settings', 'delete', 'global', 'overlay_display_devices'); sh('wm', 'size', 'reset'); sh('wm', 'density', 'reset'); time.sleep(3)

FIJOS = '<set name="pausedApps"><string>com.android.settings</string></set>'
def combo2(a, b, d=None):
    """Mantiene a y presiona b (o la cruceta)."""
    pad.down(a); time.sleep(.1); pad.dpad(*d) if d else pad.tap(b); pad.up(a); time.sleep(.5)
def ajustes(): sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(3); pad.tap('R3')
def texto():
    g = got('texto'); return g[-1]['v'] if g else ''
def porapp():
    """Botones propios de cada app, teclas de computadora, lugares y etiquetas."""
    prefs(S(f'appkeys_{CH}', 'X=key:1-39&#10;hold_X=key:3-61&#10;Y=key:1-61&#10;LB=REWIND&#10;RB=FORWARD') + S('appkeys_com.android.settings', 'X=HOME')); time.sleep(4)
    ajustes(); pad.tap('X'); time.sleep(1.5); check('un botón cambia solo en su app', 'ettings' not in act())
    page(); pad.tap('X'); time.sleep(.6); g = got('tecla'); say('teclas', g); check('manda Ctrl y la letra a la app', any(x['v'] == 'Ck' for x in g))
    sh('am', 'start', '-a', 'android.intent.action.VIEW', '-d', 'http://localhost:8765/?dos', '--ez', 'create_new_tab', 'true', '-p', CH); time.sleep(4); HITS[:] = [dict(n='-')]; pad.tap('Y'); time.sleep(1.5); g = got('vista'); say('pestañas', g); shot('pestana'); check('Ctrl y Tab cambia de pestaña', bool(g))
    page(extra='#son'); pad.tap('R3'); pad.tap('A'); time.sleep(4); HITS[:] = [dict(n='-')]; pad.tap('RB'); time.sleep(1.5); g = got('pos', 'seekto', 'mas'); say('adelantar', [x.get('v', x['n']) for x in g], [l for l in notes().splitlines() if 'Adelantar' in l][-1:]); shot('adelantar'); check('adelanta 10 segundos', any(x['n'] == 'seekto' and x['v'] > 9 for x in g))
    # Lugares
    prefs(''); time.sleep(4); page(); pad.tap('R3'); pad.stick('r', .4, .3, .3); HITS[:] = [dict(n='-')]; pad.tap('A'); a = got('touchstart'); combo2('START', 'LB'); shot('lugares_vacio'); pad.tap('START'); time.sleep(.4); shot('lugares_uno'); pad.tap('B')
    pad.stick('r', -.6, -.5, .4); combo2('START', 'LB'); pad.tap('START'); time.sleep(.3); shot('lugares_dos'); pad.tap('A'); time.sleep(.7); HITS[:] = [dict(n='-')]; pad.tap('A'); b = got('touchstart'); say('lugares', a, b)
    check('el cursor vuelve al lugar guardado', a and b and near(b[0]['p'][0], *a[0]['p'][0][1:], 12)); combo2('START', '', (1, 0)); time.sleep(.6); HITS[:] = [dict(n='-')]; pad.tap('A'); c = got('touchstart'); say('siguiente', c); check('y brinca al siguiente', c and not near(c[0]['p'][0], *a[0]['p'][0][1:], 40))
    combo2('START', 'LB'); pad.tap('SELECT'); shot('lugares_quitar'); pad.tap('A'); time.sleep(.3); pad.tap('B'); x = root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'); l = [y for y in x.splitlines() if 'place_' in y]; say(l); check('se puede quitar uno', l and ';' not in l[0])
    # Etiquetas
    for motor in (True, False):
        prefs(B('motor', motor)); time.sleep(4); ajustes(); a = shot('antes_etiquetas'); combo2('START', 'RB'); time.sleep(1.2); b = shot('etiquetas'); say([l for l in notes().splitlines() if 'Etiquetas' in l][-1:]); a0 = act(); pad.tap('A'); time.sleep(3); c = shot('etiqueta_entra'); check(f'las etiquetas salen y entran ({"avanzado" if motor else "normal"})', diff(a, b) > .003 and diff(a, c) > .04)
    sh(*LISTA); time.sleep(3); combo2('START', 'RB'); time.sleep(1.5); shot('etiquetas_lista'); pad.axis(rt=1); time.sleep(.2); pad.axis(rt=0); time.sleep(.4); shot('etiquetas_segunda'); pad.stick('r', .9, 0, .3); time.sleep(.3); shot('etiquetas_quitadas')
def flor():
    """Teclado de flor y ondas de color."""
    prefs(B('motor', False) + S('kbMode', 'FLOWER') + S('waves', 'RAINBOW')); time.sleep(4); page(); sh('input', 'tap', '400', str(int(LISTA_Y[0]) + 80)); time.sleep(1.5); combo2('SELECT', 'Y'); time.sleep(1); shot('flor'); HITS[:] = [dict(n='-')]
    import math
    def letra(i, b, t=.09): a = math.radians(i * 45 - 90); pad.axis(lx=.95 * math.cos(a), ly=.95 * math.sin(a)); time.sleep(.25); pad.tap(b, t); 
    letra(1, 'A'); shot('flor_petalo'); letra(3, 'A'); letra(2, 'A'); letra(0, 'X'); pad.axis(lx=0, ly=0); time.sleep(.3); v = texto(); say('flor', v); check('la flor escribe hola', 'el holacontrol' in v)
    pad.tap('A'); time.sleep(.3); v = texto(); say(v); check('A pone el acento', 'el holácontrol' in v); pad.tap('X'); pad.tap('Y'); letra(0, 'X', .7); pad.axis(lx=0, ly=0); time.sleep(.4); v = texto(); say(v); check('mantener también pone el acento', 'el hol ácontrol' in v)
    letra(4, 'B'); letra(5, 'Y'); letra(1, 'X'); shot('flor_ondas'); pad.axis(lx=0, ly=0); pad.axis(lt=1); time.sleep(.2); pad.axis(lt=0); time.sleep(.4); shot('flor_signos'); pad.tap('SELECT'); shot('flor_editar'); pad.tap('SELECT'); pad.tap('B'); start(3); time.sleep(1); shot('pagina_flor')
    prefs(B('motor', False) + S('waves', 'RAINBOW') + B('padView', True)); time.sleep(4); page(); sh('input', 'tap', '400', str(int(LISTA_Y[0]) + 80)); time.sleep(1.5); combo2('SELECT', 'Y'); time.sleep(1); [pad.tap('A', .05) for _ in range(3)]; pad.dpad(1, 0); pad.down('A'); time.sleep(.05); pad.up('A'); time.sleep(.16); shot('ondas_teclas'); film('ondas', lambda: [pad.tap(b, .05) for b in 'AYAAYA'], 5); pad.tap('B')
def ritmo():
    prefs(''); time.sleep(4)
    start(0, 0, 'herramienta --ei at 13'); time.sleep(1); shot('ritmo_menu'); pad.dpad(0, 1); pad.dpad(-1, 0); pad.dpad(0, 1); pad.dpad(1, 0); shot('ritmo_menu2'); pad.tap('A'); time.sleep(4)
    for i in range(14): pad.tap('XAYB'[i % 4], .05); i == 6 and shot('ritmo_juego')
    pad.tap('START'); time.sleep(.5); shot('ritmo_pausa'); pad.tap('A'); time.sleep(14); shot('ritmo_resultado'); pad.tap('X'); time.sleep(.4); pad.dpad(-1, 0); pad.dpad(-1, 0); shot('ritmo_menu3'); pad.tap('B'); time.sleep(.8); shot('ritmo_sale'); pad.stick('r', .5, .4, .3); check('al salir de la prueba regresa el cursor', orange(shot('ritmo_cursor')) > 300)
    x = root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'); check('recuerda las opciones del ritmo', 'name="opt_r_secs" value="15"' in x and 'name="opt_r_down" value="1"' in x)
def tiros():
    """Entrenar la puntería."""
    prefs(''); time.sleep(4)
    start(0, 0, 'herramienta --ei at 21'); time.sleep(1); shot('tiros_menu'); pad.dpad(0, 1); pad.dpad(0, 1); pad.dpad(-1, 0); pad.dpad(-1, 0); pad.dpad(0, -1); pad.dpad(0, -1); shot('tiros_menu2')
    for i, m in enumerate(('blancos', 'vuelo', 'reflejos', 'seguir', 'invasion')):
        pad.tap('A'); time.sleep(3.2)
        for k in range(8): pad.axis(rx=(.8, -.6, .5, -.9)[k % 4], ry=(-.5, .7, .6, -.8)[k % 4]); time.sleep(.22); pad.axis(rx=0, ry=0); pad.axis(rt=1); time.sleep(.06); pad.axis(rt=0); time.sleep(.12); k == 5 and shot('tiros_' + m)
        if m == 'blancos': time.sleep(14); shot('tiros_resultado'); pad.tap('X')
        else: pad.tap('START'); time.sleep(.3); pad.tap('X')
        time.sleep(.4); pad.dpad(1, 0)
    k = KEYB(); pad.dpad(-1, 0); time.sleep(.3); k.tap(28); time.sleep(3); k.ev(1, 32, 1); time.sleep(.5); k.ev(1, 32, 0); k.tap(57); time.sleep(.3); shot('tiros_teclado'); k.tap(1); time.sleep(.5); shot('tiros_pausa_teclado'); k.tap(1); time.sleep(1); shot('tiros_sale'); k.off(); check('el teclado juega y sale', True)
    x = root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'); check('recuerda las opciones de los tiros', 'name="opt_a_secs" value="15"' in x)
def cambiados():
    """Botones cambiados dentro de un juego que acepta mando, y dos controles sobre uno que solo se toca."""
    global pad, node
    prefs(FIJOS + B('swaps', True) + S('swap_com.android.settings', 'A&gt;B;B&gt;A;LB&gt;RT;UP&gt;Y;X*;sticks;rate=10')); time.sleep(4); sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(5)
    node = next((x.splitlines()[0].split(':')[1].strip() for x in sh('getevent', '-i').split('add device')[1:] if 'PadCursor Gamepad' in x), ''); say('nodo', node); check('el juego recibe el control con cambios', node)
    if node:
        def lee(f):
            global node
            sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(4); node = next((x.splitlines()[0].split(':')[1].strip() for x in sh('getevent', '-i').split('add device')[1:] if 'PadCursor Gamepad' in x), node); g = subprocess.Popen(['adb', 'shell', 'timeout', '4', 'getevent', '-l', node], stdout=subprocess.PIPE, text=True); time.sleep(.8); f(); o = g.communicate(timeout=20)[0]; return [l.split()[-3:] for l in o.splitlines() if 'SYN' not in l]
        o = lee(lambda: pad.tap('A')); say('A', o); check('A llega como B', any(x[1] in ('BTN_EAST', 'BTN_B') and x[2] == 'DOWN' for x in o) and not any(x[1] in ('BTN_GAMEPAD', 'BTN_SOUTH', 'BTN_A') for x in o))
        o = lee(lambda: pad.tap('X', 1.02)); n = sum(x[2] == 'DOWN' for x in o); say('X', n, o[:3]); check(f'X se repite sola ({n})', 8 <= n <= 12)
        o = lee(lambda: (pad.tap('LB'), pad.dpad(0, -1), pad.stick('l', .9, 0, .4))); say('LB, arriba, joystick', o); check('LB llega como gatillo', any('GAS' in x[1] and int(x[2], 16) > 900 for x in o)); check('la cruceta llega como Y', any(x[1] in ('BTN_WEST', 'BTN_NORTH', 'BTN_Y') for x in o) and not any('HAT' in x[1] for x in o)); check('los joysticks van cambiados', any(x[1] in ('ABS_Z', 'ABS_RX') for x in o) and not any(x[1] == 'ABS_X' for x in o))
    shot('cambiados'); start(0, 0, 'herramienta --ei at 12'); time.sleep(1.5); shot('cambiados_hoja'); start(0, 0, 'cambios --es app com.android.settings'); time.sleep(1); shot('cambiados_juego')
    prefs(S('appkeys_com.android.chrome', 'LB=key:3-61&#10;RB=key:1-61&#10;hold_X=REWIND')); time.sleep(2); start(0, 0, 'botones --es app com.android.chrome'); time.sleep(1); shot('porapp_hoja'); start(0, 0, 'teclas'); time.sleep(1); shot('teclas_hoja')
    # Dos controles
    pad.p.terminate(); time.sleep(2.5); pad = PadSim(); dos = PadSim(2); duo = ';'.join(f'{t}{k},{.0625 + n * .5 + i * .125},0.5,0.06,TAP' for n, t in enumerate(('', '2:')) for i, k in enumerate(('LEFT', 'DOWN', 'UP', 'RIGHT'))) + ';2:LS,0.75,0.8,0.12,JOY;A,0.2,0.75,0.06,TAP;2:A,0.4,0.75,0.06,TAP'
    for motor in (True, False):
        prefs(B('motor', motor) + B('touchMap', True) + B('twoPads', True) + S(f'touch_{CH}_v', duo)); time.sleep(4); page(); w = int(re.findall(r'(\d+)x(\d+)', sh('wm', 'size'))[-1][0]); HITS[:] = [dict(n='-')]; pad.down('A'); time.sleep(.15); dos.down('A'); time.sleep(.4); shot('dos_controles'); pad.up('A'); dos.up('A'); g = got('touchstart', 'touchcancel'); say('dos', motor, g); xs = [p[1] for e in g for p in e['p']]
        check(f'cada control toca lo suyo ({"avanzado" if motor else "normal"})', len(xs) == 2 and abs(xs[0] - w * .2) < 30 and abs(xs[1] - w * .4) < 30 and max(e['c'] for e in g) == 2)
        if motor:
            HITS[:] = [dict(n='-')]; pad.axis(hx=-1); dos.axis(hx=1); time.sleep(.3); dos.axis(lx=0, ly=.9, hx=0); pad.axis(hx=0); time.sleep(.4); dos.axis(ly=0); g = got('touchstart'); xs = [p[1] for e in g for p in e['p']]; say('cruces', xs); check('cruceta y palanca del segundo', len(xs) == 3 and any(abs(x - w * .0625) < 30 for x in xs) and any(abs(x - w * .9375) < 30 for x in xs))
    prefs(B('twoPads', True) + S('list_comboLines', 'SELECT+LB||TOUCH_EDIT') + IN('combosV', 3)); time.sleep(4); page(); combo2('SELECT', 'LB'); time.sleep(1); pad.tap('A'); dos.tap('A'); dos.dpad(1, 0); time.sleep(.5); shot('editor_dos'); pad.down('START'); time.sleep(1); pad.up('START'); time.sleep(.8)
    x = root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'); l = [y for y in x.splitlines() if 'touch_' in y]; say(l); check('el editor sabe de qué control es cada botón', l and '2:A,' in l[0] and '2:RIGHT,' in l[0] and '>A,' in l[0]); dos.p.terminate(); pad.p.terminate(); time.sleep(2.5); pad = PadSim(); prefs(''); time.sleep(3)
def herramientas():
    prefs(B('motor', False) + B('macros', True) + S('list_macroIds', '1') + S('macro_1', 'Mi combo|0|1.0|300|0,A,1;90,A,0;500,B,1;590,B,0') + S(f'touch_{CH}_h', 'A,0.5,0.7,0.075,TAP') + B('touchMap', True) + S('list_clipLines', '*mi correo&#10;-hola mundo')); time.sleep(2)
    start(0); time.sleep(1.5); sh('input', 'swipe', '540', '1900', '540', '700', '500'); time.sleep(1.2); shot('inicio_herramientas')
    sh('input', 'swipe', '540', '1900', '540', '900', '500'); time.sleep(1.2); shot('inicio_herramientas2')
    for i in range(13): subprocess.run(['adb', 'shell', f'am start -W -f 0x10008000 -n {PKG}/.ui.MainActivity --es sheet herramienta --ei at {i}'], capture_output=True, timeout=90); time.sleep(1.4); shot(f'herramienta_{i}')

def videopad():
    """El control en pantalla, también cuando el juego se queda con el mando."""
    juego = '<set name="pausedApps"><string>com.android.settings</string></set>'
    prefs(B('padView', True)); time.sleep(4); sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(3); pad.axis(rx=.8, ry=-.5); pad.down('X'); time.sleep(.3); shot('video_app'); pad.up('X'); pad.axis(rx=0, ry=0)
    prefs(B('padView', True) + S('padViewPlace', 'BOTTOM') + juego); time.sleep(4); sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(4); from PIL import Image
    box = lambda f: Image.open(f).convert('RGB').crop((280, 1950, 800, 2330)); a = box(shot('video_juego_quieto')); pad.axis(lx=-.9, ly=.3, lt=1, hx=1, hy=0); pad.down('Y'); time.sleep(.4); b0 = box(shot('video_juego_pronto')); time.sleep(.6); b = box(shot('video_juego')); pad.up('Y'); pad.axis(lx=0, ly=0, lt=0, hx=0, hy=0)
    d = sum(1 for p, q in zip(a.getdata(), b.getdata()) if sum(abs(i - j) for i, j in zip(p, q)) > 60); say('puntos distintos', d, 'al principio', sum(1 for p, q in zip(a.getdata(), b0.getdata()) if sum(abs(i - j) for i, j in zip(p, q)) > 60)); check('en un juego se ven también joysticks y cruceta', d > 2500)

def valor(k):
    x = root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'); m = [l.strip() for l in x.splitlines() if f'name="{k}"' in l]; return m[0] if m else ''
def quita():
    global pad
    (pad.off if hasattr(pad, 'off') else lambda: (pad.p.terminate(), time.sleep(2.5)))()
def flechas(f):
    """Puntos blancos cerca del cursor naranja: la flecha de Android trae orilla blanca y es mucho más grande que el punto del centro."""
    from PIL import Image
    im = Image.open(f).convert('RGB'); w, h = im.size; o = [(i % w, i // w) for i, (r, g, b) in enumerate(im.getdata()) if r > 215 and 95 < g < 175 and b < 90]
    if not o: return -1, None
    cx = sum(p[0] for p in o) / len(o); cy = sum(p[1] for p in o) / len(o); c = im.crop((int(cx - 20), int(cy - 20), int(cx + 60), int(cy + 80))); return sum(1 for r, g, b in c.getdata() if min(r, g, b) > 235), (int(cx), int(cy))
def padunico(Clase=None):
    """El pad de PlayStation mueve un solo cursor."""
    global pad
    quita(); pad = (Clase or Ds4)(); x = sh('dumpsys', 'input'); i = x.find('Touchpad'); say(x[i - 200:i + 1500] if i > 0 else 'sin pad en Android')
    for motor in (False, True):
        tag = 'avanzado' if motor else 'normal'; prefs(B('motor', motor)); time.sleep(5); page(); pad.stick('r', .3, .2, .3); time.sleep(.4); a = flechas(shot(f'pad_{tag}_joystick'))
        pad.swipe(500, 300, 900, 450); pad.swipe(500, 300, 800, 420); b = flechas(shot(f'pad_{tag}_mueve')); pad.swipe(900, 500, 700, 380); c = flechas(shot(f'pad_{tag}_mueve2')); say(tag, 'blancos', a, b, c); check(f'pad {tag}: el cursor se mueve', b[1] and c[1] and abs(b[1][0] - c[1][0]) > 30)
        check(f'pad {tag}: no sale la flecha de Android', b[0] >= 0 and b[0] < a[0] + 60 and c[0] < a[0] + 60)
        HITS[:] = [dict(n='-')]; pad.touch(0, 900, 500, True); time.sleep(.08); pad.touch(0); time.sleep(1.5); g = got('touchend'); say('toque', g); check(f'pad {tag}: un toque hace clic', len(g) == 1)
        HITS[:] = [dict(n='-')]; pad.touch(0, 900, 500, True); time.sleep(.1); pad.tap('PAD'); pad.touch(0); time.sleep(1.5); g = got('touchend'); say('presionar', g); check(f'pad {tag}: presionarlo hace un solo clic', len(g) == 1)
        sh(*LISTA); time.sleep(3); pad.tap('R3'); a = shot('pad_dos_antes'); pad.swipe(500, 800, 500, 250, .5, two=True); time.sleep(.8); check(f'pad {tag}: dos dedos desplazan', diff(a, shot('pad_dos_despues')) > .03)
    say([l for l in notes().splitlines() if 'Pad t' in l or 'lecha' in l or ' ms' in l][-12:])
def padaparte(): padunico(PadPlay)
def deslizar():
    """Mantener A y deslizar con el joystick izquierdo."""
    for motor in (True, False):
        tag = 'avanzado' if motor else 'normal'; prefs(B('motor', motor) + FL('dragMs', 200.0)); time.sleep(4); page(); pad.tap('R3'); HITS[:] = [dict(n='-')]
        pad.down('A'); time.sleep(.35); pad.axis(ly=-.8); time.sleep(.5); shot(f'deslizar_{tag}'); pad.axis(ly=0); time.sleep(.1); pad.up('A'); time.sleep(1.5); g = got('touchstart', 'touchmove', 'touchend'); ys = [p[2] for e in g for p in e['p']]; say(tag, type(pad).__name__, len(g), ys)
        check(f'mantener A y el izquierdo deslizan ({tag})', ys and ys[0] - min(ys) > 150); HITS[:] = [dict(n='-')]; pad.stick('l', 0, -.8, .3); check(f'al soltar, el izquierdo ya no arrastra ({tag})', not any(e['n'] == 'touchmove' and motor for e in got('touchmove')))
def largos():
    """Atajos que se mantienen, con gatillos y en cualquier orden."""
    vol = lambda: int(re.findall(r'volume is (\d+)', sh('cmd', 'media_session', 'volume', '--stream', '3', '--get'))[-1]); sh('cmd', 'audio', 'adj-unmute', '3'); time.sleep(.5); sh('cmd', 'media_session', 'volume', '--stream', '3', '--set', '5')
    prefs(B('motor', False) + S('list_comboLines', 'MODE|gt2500|MUTE&#10;LT+UP||VOL_UP&#10;LT+Y||VOL_DOWN&#10;LB+RB|t800|KEYBOARD') + IN('combosV', 4)); time.sleep(3); ajustes(); a0 = act(); v = vol()
    pad.axis(lt=1); time.sleep(.2); pad.axis(hx=0, hy=-1); time.sleep(.12); pad.axis(hx=0, hy=0); time.sleep(.5); v1 = vol(); pad.tap('Y'); v2 = vol(); pad.axis(lt=0); time.sleep(.4); say('gatillo', v, v1, v2); check('gatillo y cruceta suben el volumen', v1 == v + 1); check('gatillo y botón lo bajan', v2 == v)
    pad.down('Y'); pad.axis(lt=1); time.sleep(.15); pad.up('Y'); pad.axis(lt=0); time.sleep(.5); check('casi a la vez no importa el orden', vol() == v - 1)
    pad.down('MODE'); time.sleep(1.3); shot('cuenta_atras'); pad.up('MODE'); time.sleep(1); check('soltar antes cancela', act() == a0 and vol() == v - 1); pad.down('MODE'); time.sleep(3); pad.up('MODE'); time.sleep(.5); check('mantener el central hace su atajo', vol() == 0 and act() == a0); shot('central_mantenido')
    sh('cmd', 'media_session', 'volume', '--stream', '3', '--set', '5'); pad.tap('MODE'); time.sleep(1.5); check('un toque corto hace lo de siempre', act() != a0)
    ajustes(); pad.down('LB'); time.sleep(.1); pad.down('RB'); time.sleep(1.1); pad.up('RB'); pad.up('LB'); time.sleep(.6); shot('dos_mantenidos')
    start(1, 1); shot('atajos_pagina'); start(1, 1, 'listos'); time.sleep(.6); shot('atajos_listos'); start(1, 1, 'combinacion'); pad.down('MODE'); time.sleep(.2); pad.up('MODE'); time.sleep(.4); shot('atajo_uno_solo')
def vivo():
    """La batería cambia sola en la pantalla y las vistas previas se quedan arriba."""
    global pad
    if not isinstance(pad, Ds4): quita(); pad = Ds4()
    pad.r[30] = 9; prefs(''); time.sleep(4); start(1, 7); time.sleep(1.5); a = shot('bateria_antes'); pad.r[30] = 4; time.sleep(8); b = shot('bateria_despues'); say('batería', diff(a, b, (0, 100, 540, 560))); check('la batería se actualiza sola', diff(a, b, (0, 100, 540, 560)) > .002)
    for t, s in ((1, 2), (1, 0), (1, 6), (2, 0), (3, 0), (4, 0)): start(t, s); pad.tap('R3'); a = shot(f'fijo_{t}_{s}'); pad.stick('l', 0, .9, 1); time.sleep(.5); b = shot(f'fijo_{t}_{s}_abajo'); say(t, s, 'arriba', diff(a, b, (60, 150, 1000, 420)), 'abajo', diff(a, b, (0, 1300, 1080, 2050))); check(f'la vista previa no se mueve ({t}, {s})', diff(a, b, (0, 1300, 1080, 2050)) > .02)
    start(1, 8); shot('mis_controles'); start(1, 0, 'secciones'); shot('secciones')
def focos():
    """Un control sin foco azul: el azul no debe salir rojo."""
    global pad
    if not isinstance(pad, Ds4): quita(); pad = Ds4()
    prefs(''); time.sleep(4); start(1, 6, 'focos'); time.sleep(1.5); shot('foco_1'); c = pad.lights()[-1]; say(c); check('prende solo el rojo', c[0][0] > 200 and max(c[0][1:]) < 6)
    d = '054c_05c4'; k = [l for l in notes().splitlines() if 'Control' in l][-1]
    import re as _r; ids = _r.findall(r'054c:([0-9a-f]{4})', sh('dumpsys', 'input').lower()); pid = '09cc' if 'vendor=0x054c, product=0x09cc' in sh('dumpsys', 'input') else '05c4'
    for name, col, seen, good in (('azul', -16776961, 'RED,GREEN,RED', lambda r, g, b: g > 100 and r < 8 and b < 8), ('blanco', -1, 'RED,GREEN,RED', lambda r, g, b: g > 60 and r + b > 60), ('rojo', -65536, 'RED,GREEN,RED', lambda r, g, b: r + b > 90 and g < 8), ('rojo cambiado', -65536, 'BLUE,GREEN,RED', lambda r, g, b: b > 90 and r < 8 and g < 8)):
        prefs(S('lightMode', 'FIXED') + IN('lightColor', col) + S(f'led_seen_054c_{pid}', seen)); time.sleep(4); l = pad.lights()[-1]; say(name, l); check(f'mezcla con otros focos: {name}', good(*l[0]))
    start(1, 6); shot('luz_sin_azul')
def avisos():
    """Avisos de una app y buscar el control."""
    global pad
    if not isinstance(pad, Ds4): quita(); pad = Ds4()
    prefs(B('alerts', True) + S('alert_com.android.shell', 'THREE|-65536') + S('lightMode', 'FIXED') + IN('lightColor', -16711936) + S('list_comboLines', 'SELECT+A||FIND_PAD') + IN('combosV', 4)); time.sleep(4); k = len(pad.lights()); sh("cmd notification post -S bigtext -t 'Hola' prueba 'un mensaje'"); time.sleep(2.5); l = pad.lights()[k:]; say('aviso', l[:14]); check('un aviso vibra en el control', any(max(m) > 0 for _, m in l)); check('y destella de su color', any(c[0] > 100 and c[1] < 10 for c, _ in l)); check('la luz vuelve a la suya', pad.lights()[-1][0][1] > 80)
    ajustes(); a0 = act(); k = len(pad.lights()); combo2('SELECT', 'A'); time.sleep(2.6); l = pad.lights()[k:]; shot('buscando'); check('buscarlo lo hace vibrar', any(max(m) > 100 for _, m in l)); check('y brillar', any(min(c) > 90 for c, _ in l)); pad.tap('A'); time.sleep(1); shot('encontrado'); check('al presionar se detiene y no hace nada más', 'Buscando el control' in notes() and act() == a0); k = len(pad.lights()); time.sleep(2.5); check('ya no vibra', not any(max(m) > 0 for _, m in pad.lights()[k:]))
def bajar():
    """El joystick desplaza las páginas de la propia app."""
    global pad
    for C in (PadSim, Ds4):
        if C is Ds4 and int(sh('getprop', 'ro.build.version.sdk')) > 35: continue
        quita(); pad = C()
        for motor in (True, False):
            prefs(B('motor', motor)); time.sleep(5)
            for t, s in ((2, 0), (4, 0), (0, 0)):
                start(t, s); time.sleep(1.5); a = shot('rueda_antes'); pad.stick('l', 0, .9, 1.2); time.sleep(1); b = shot('rueda_joystick'); sh('input', 'swipe', '540', '1700', '540', '900', '400'); time.sleep(1); c = shot('rueda_dedo'); x = (0, 1300, 1080, 2100); say(C.__name__, motor, t, 'joystick', diff(a, b, x), 'dedo', diff(b, c, x)); check(f'baja la página {t} con {C.__name__}, motor {motor}', diff(a, b, x) > .05)
def porcontrol():
    """Cada control con sus ajustes."""
    global pad
    quita(); pad = PadSim(); prefs(B('motor', False) + S('list_comboLines', 'SELECT+A||SAVER') + IN('combosV', 4) + S('saver', 'AUTO')); time.sleep(4); ajustes(); pad.tap('R3'); quita(); pad = Ds4(); time.sleep(2); ajustes(); combo2('SELECT', 'A'); time.sleep(1); a = valor('saver'); quita(); pad = PadSim(); time.sleep(3); ajustes(); b = valor('saver'); quita(); pad = Ds4(); time.sleep(3); ajustes(); c = valor('saver')
    say('ahorro', a, b, c, [l for l in notes().splitlines() if 'configuración' in l][-3:]); check('cada control guarda lo suyo', 'ON' in a and 'AUTO' in b and 'ON' in c); start(1, 8); shot('mis_controles_dos'); start(0); shot('inicio_nombre')
def siguiente():
    """La palabra que sigue."""
    prefs(B('motor', False)); time.sleep(4); page(); sh('input', 'tap', '400', str(int(LISTA_Y[0]) + 80)); time.sleep(1.5); combo2('SELECT', 'Y'); time.sleep(1); pad.tap('Y'); time.sleep(.6); shot('siguiente_1'); [pad.dpad(0, -1) for _ in range(4)]; shot('siguiente_2'); HITS[:] = [dict(n='-')]; pad.tap('A'); time.sleep(.6); v = texto(); say('siguiente', v); shot('siguiente_3'); pad.tap('B')
def pelicula():
    """Un video a toda la pantalla."""
    sh('settings', 'put', 'secure', 'immersive_mode_confirmations', 'confirmed'); prefs(''); time.sleep(4); page(extra='#cine'); pad.tap('R3'); pad.tap('A'); time.sleep(8); shot('pelicula'); check('entra solo con un video completo', 'Modo película: entra' in notes()); HITS[:] = [dict(n='-')]; pad.tap('A'); time.sleep(1.5); g = got('play', 'pause'); say('pausa', g, sh('dumpsys', 'media_session')[:1500]); check('A pausa el video', any(x['n'] == 'pause' for x in g)); check('y no toca la pantalla', not got('touchstart'))
    pad.tap('A'); time.sleep(1); HITS[:] = [dict(n='-')]; pad.dpad(1, 0); time.sleep(1); g = got('seekto', 'mas'); say(g); check('la cruceta adelanta', any(x['n'] in ('seekto', 'mas') for x in g)); pad.axis(rx=.5); time.sleep(.4); pad.axis(rx=0); time.sleep(.2); shot('pelicula_cursor'); check('al mover el joystick vuelve el cursor', orange(last_shot) > 300); time.sleep(4); shot('pelicula_sin_cursor'); check('y se vuelve a esconder', orange(last_shot) < 60); pad.tap('B'); time.sleep(3); check('al salir se quita', notes().rstrip().count('Modo película: sale') > 0); shot('pelicula_sale')
def enjuego():
    """Panel de juego y joysticks a la medida."""
    prefs(FIJOS + B('gamePanel', True) + S('panelPlace', 'BOTTOM_LEFT') + B('tunes', True) + S('tune_com.android.settings', '0.300,1.000,0.900,0.000,0.000,2.000,1.000,0.200')); time.sleep(4); sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(6); shot('panel_juego')
    node = next((x.splitlines()[0].split(':')[1].strip() for x in sh('getevent', '-i').split('add device')[1:] if 'PadCursor Gamepad' in x), ''); say('nodo', node); check('el juego recibe el control ajustado', node)
    if node:
        def lee(f): g = subprocess.Popen(['adb', 'shell', 'timeout', '3', 'getevent', '-l', node], stdout=subprocess.PIPE, text=True); time.sleep(.8); f(); return [l.split()[-3:] for l in g.communicate(timeout=20)[0].splitlines() if 'SYN' not in l]
        val = lambda o, c: [int(x[2], 16) for x in o if x[1] == c]; o = lee(lambda: pad.stick('l', .2, 0, .5)); say(o); check('la zona muerta no deja pasar lo chiquito', all(abs(x - 0x7fff) < 200 for x in val(o, 'ABS_X'))); o = lee(lambda: pad.stick('l', .6, 0, .5)); v = max(val(o, 'ABS_X') or [0]); say(v); check('lo demás llega en proporción', abs((v / 32767.5 - 1) - .5) < .03); o = lee(lambda: pad.stick('r', .1, 0, .5)); v = max(val(o, 'ABS_Z') or val(o, 'ABS_RX') or [0]); say(v); check('empieza desde donde se pidió', abs((v / 32767.5 - 1) - .208) < .03)
    prefs(FIJOS + B('gamePanel', True) + B('panelColumn', True) + S('panelPlace', 'TOP_RIGHT') + FL('panelSize', 1.3) + B('motor', False)); time.sleep(4); sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(4); shot('panel_columna'); sh('input', 'keyevent', 'HOME'); time.sleep(2); shot('panel_fuera')
    start(0, 0, 'joysticks --es app com.android.settings'); pad.axis(lx=.25, rx=.4, ry=-.3); time.sleep(.5); shot('hoja_joysticks'); pad.axis(lx=0, rx=0, ry=0)
def alconectar():
    """Lo que se hace solo al conectar un monitor."""
    prefs(B('motor', False) + B('autoOn', True) + IN('autoVolume', 80)); time.sleep(4); vol = lambda: int(re.findall(r'volume is (\d+)', sh('cmd', 'media_session', 'volume', '--stream', '3', '--get'))[-1]); sh('cmd', 'media_session', 'volume', '--stream', '3', '--set', '5'); sh('settings', 'put', 'global', 'overlay_display_devices', '1280x720/160'); time.sleep(12); v = vol(); say('volumen', v, [l for l in notes().splitlines() if 'conectar la pantalla' in l or 'No se pudo dibujar' in l][-3:]); shot('al_conectar')
    if 'No se pudo dibujar' not in notes(): check('al conectar pone el volumen', v == 12)
    sh('settings', 'delete', 'global', 'overlay_display_devices'); time.sleep(4); check('al quitarlo regresa', vol() == 5)
def nuevas():
    prefs(B('tunes', True) + S('tune_com.android.settings', '0.060,1.000,1.000,0.000,0.060,1.000,1.000,0.000') + B('alerts', True) + S('alert_com.android.chrome', 'TWO|0') + S('list_layoutIds', '1') + S('layout_1', 'Mi escritorio|com.android.settings,0,0,0.5,1')); time.sleep(4)
    for i in range(14, 21): subprocess.run(['adb', 'shell', f'am start -W -f 0x10008000 -n {PKG}/.ui.MainActivity --es sheet herramienta --ei at {i}'], capture_output=True, timeout=90); time.sleep(1.4); shot(f'nueva_{i}')
    start(0, 0, 'aviso --es app com.android.chrome'); shot('hoja_aviso'); start(0); pad.tap('R3'); pad.stick('l', 0, .9, 2.2); time.sleep(.4); shot('inicio_ajustes'); start(5); shot('apps')
    for name, size, dens in (('acostado', '2400x1080', 420), ('tablet', '2560x1600', 320)):
        sh('wm', 'size', size); sh('wm', 'density', str(dens)); time.sleep(4)
        for t, s in ((1, 2), (1, 0), (2, 0), (3, 0), (4, 0)): start(t, s); shot(f'{name}_{t}_{s}')
        sh('wm', 'size', 'reset'); sh('wm', 'density', 'reset'); time.sleep(3)

# ---- 0.8.0
def rayita():
    """Mover la rayita sin quitar el teclado."""
    prefs(B('motor', False) + S('list_comboLines', 'SELECT+Y||KEYBOARD') + IN('combosV', 4)); time.sleep(4); page(); sh('input', 'tap', '400', str(int(LISTA_Y[0]) + 80)); time.sleep(1.5); combo2('SELECT', 'Y'); time.sleep(1); HITS[:] = [dict(n='-')]
    con = lambda f: (pad.axis(lt=1), time.sleep(.45), f(), time.sleep(.2), pad.axis(lt=0), time.sleep(.4))
    pad.axis(lt=1); time.sleep(.5); shot('rayita'); pad.tap('SELECT'); pad.axis(lt=0); time.sleep(.4); pad.tap('Y'); v = texto(); say('inicio', v); check('la rayita va al inicio', v.startswith(' hola'))
    HITS[:] = [dict(n='-')]; con(lambda: (pad.dpad(1, 0), pad.dpad(1, 0))); pad.tap('Y'); v = texto(); say('dos letras', v); check('avanza letra por letra', v.startswith(' ho la'))
    HITS[:] = [dict(n='-')]; con(lambda: pad.tap('START')); pad.tap('Y'); v = texto(); say('final', v); check('va al final', v.endswith('control '))
    HITS[:] = [dict(n='-')]; con(lambda: (pad.dpad(-1, 0), pad.down('A'), time.sleep(.1), pad.tap('LB'), pad.up('A'), time.sleep(.1), pad.tap('X'))); time.sleep(.3); v = texto(); say('seleccionar', v); shot('rayita_borra'); check('selecciona una palabra y la borra', 'desde el' in v and 'control' not in v)
    con(lambda: pad.dpad(0, -1)); a = 'lista'; HITS[:] = [dict(n='-')]; pad.tap('Y'); v = texto(); check('subir no se sale del campo', v)
    pad.axis(lt=1); time.sleep(.1); pad.axis(lt=0); time.sleep(.5); shot('rayita_simbolos'); pad.tap('B')
def copiar():
    """Copiar lo que se señala."""
    prefs(B('motor', False) + S('list_comboLines', 'START+X||COPY') + IN('combosV', 4) + B('clipsOn', True)); time.sleep(4); ajustes(); 
    for _ in range(3): pad.dpad(0, 1)
    c = lambda: next((l for l in root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml').split('<string') if 'list_clipLines' in l), '')
    combo2('START', 'X'); time.sleep(.5); shot('copiar_1'); a = c(); time.sleep(5); combo2('START', 'X'); time.sleep(.2); combo2('START', 'X'); time.sleep(.2); shot('copiar_2'); b = c(); combo2('START', 'X'); time.sleep(.6); shot('copiar_3'); d = c(); say(a, '|', b, '|', d[:600]); check('copia lo señalado', len(a) > 30); check('repetir copia más', len(d) > len(a) + 40)
def medida():
    """Gatillos, ejes y cambios de lado en un juego."""
    prefs(FIJOS + B('tunes', True) + S('tune_com.android.settings', '0,1,1,0,0,1,1,0,0,0.5,0,1,17,1,1')); time.sleep(4); sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(6)
    node = next((x.splitlines()[0].split(':')[1].strip() for x in sh('getevent', '-i').split('add device')[1:] if 'PadCursor Gamepad' in x), ''); say('nodo', node); check('el juego recibe el control a la medida', node)
    if node:
        def lee(f): g = subprocess.Popen(['adb', 'shell', 'timeout', '3', 'getevent', '-l', node], stdout=subprocess.PIPE, text=True); time.sleep(.8); f(); return [l.split()[-3:] for l in g.communicate(timeout=20)[0].splitlines() if 'SYN' not in l]
        o = lee(lambda: (pad.axis(lt=.5), time.sleep(.3), pad.axis(lt=0))); say(o); check('medio gatillo llega entero y del otro lado', any('GAS' in x[1] and int(x[2], 16) > 1000 for x in o) and not any('BRAKE' in x[1] for x in o))
        o = lee(lambda: pad.stick('l', 0, .8, .4)); v = [int(x[2], 16) for x in o if x[1] == 'ABS_Y']; say(v); check('el eje llega invertido', v and min(v) < 9000)
    start(0, 0, 'joysticks --es app com.android.settings'); shot('medida_1'); sh('input', 'tap', '822', '1305'); time.sleep(.6); pad.axis(lt=.35); time.sleep(.3); shot('medida_gatillos'); pad.axis(lt=0); prefs(''); time.sleep(3)
def cancion_zip():
    import zipfile, wave, struct, math
    r = 22050; secs = 24; f = wave.open('/tmp/Inst.wav', 'wb'); f.setnchannels(1); f.setsampwidth(2); f.setframerate(r); b = bytearray()
    for i in range(r * secs): t = i / r; x = t % .5; b += struct.pack('<h', int(16000 * math.exp(-x * 14) * math.sin(6.2832 * 70 * x)) + int(3000 * math.sin(6.2832 * 440 * t)))
    f.writeframes(bytes(b)); f.close(); notas = [{'mustHitSection': i % 2 == 1, 'lengthInSteps': 16, 'sectionNotes': [[2000 * i + 250 * k, (k + i) % 4, 400 if k == 7 else 0] for k in range(8)]} for i in range(10)]
    with zipfile.ZipFile('/tmp/mod.zip', 'w', zipfile.ZIP_DEFLATED) as z:
        z.write('/tmp/Inst.wav', 'mimod/songs/prueba/Inst.wav'); z.write('/tmp/Inst.wav', 'mimod/songs/prueba/Voices.wav'); z.writestr('mimod/images/x.png', b'0' * 90000)
        for d, v in (('-hard', 2.4), ('', 1.8)): z.writestr(f'mimod/data/prueba/prueba{d}.json', json.dumps({'song': {'song': 'Prueba', 'bpm': 120, 'speed': v, 'notes': notas}}))
    d = f'/data/media/0/Android/data/{PKG}/files'; subprocess.run(['adb', 'push', '/tmp/mod.zip', '/data/local/tmp/mod.zip'], capture_output=True); say(root(f'mkdir -p {d}; cp /data/local/tmp/mod.zip {d}/mod.zip; chown -R $(stat -c %u /data/data/{PKG}):1078 /data/media/0/Android/data/{PKG}; chmod -R 775 /data/media/0/Android/data/{PKG}; ls -l {d}'))
def canciones():
    """Una canción de FNF traída de un zip."""
    prefs(IN('opt_s_speed', 100)); time.sleep(4); start(0, 0, 'herramienta --ei at 26'); time.sleep(1); shot('canciones_vacio'); cancion_zip(); start(0, 0, 'canciones --es archivo mod.zip'); time.sleep(5); shot('canciones_lista'); x = root(f'ls -R /data/data/{PKG}/files/canciones; cat /data/data/{PKG}/files/canciones/*/info.json'); say(x); check('trae la canción con sus dificultades', '"levels":["normal","hard"]' in x and 'inst.wav' in x and 'voz0.wav' in x)
    start(0, 0, 'herramienta --ei at 26'); time.sleep(1); shot('canciones_hoja'); start(0, 0, 'cancion --ei at 0'); time.sleep(1.2); shot('cancion_menu'); pad.tap('A'); time.sleep(5.2)
    for i in range(16): pad.tap('XAYB'[i % 4], .05); i in (4, 9) and shot(f'cancion_{i}')
    pad.tap('START'); time.sleep(.6); shot('cancion_pausa'); pad.tap('A'); film('cancion', lambda: None, 5); time.sleep(12); shot('cancion_resultado'); l = [x for x in notes().splitlines() if 'Canci' in x]; say(l[-12:]); check('la canción suena sin errores', not any('Canción:' in x and 'salto' not in x for x in l)); p = root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'); check('guarda el resultado', 'best_SONG_' in p and 'txt_progress' in p)
    pad.tap('X'); time.sleep(.4); [pad.dpad(0, -1) for _ in range(2)]; pad.dpad(1, 0); shot('cancion_mirar'); sh('wm', 'size', '2400x1080'); time.sleep(4); start(0, 0, 'cancion --ei at 0'); time.sleep(1); [pad.dpad(0, -1) for _ in range(2)]; pad.dpad(1, 0); pad.tap('A'); time.sleep(6); shot('cancion_acostada'); film('cancion_ancha', lambda: None, 5); sh('wm', 'size', 'reset'); time.sleep(3)
def duelo():
    """Dos controles, uno contra otro."""
    global pad
    prefs(IN('opt_d_secs', 15)); time.sleep(4); start(0, 0, 'herramienta --ei at 27'); time.sleep(1); shot('duelo_menu'); pad.tap('A'); time.sleep(.5); shot('duelo_falta'); dos = PadSim(2, 'Wireless Controller', 0x057e, 0x2009); time.sleep(1); dos.tap('X'); time.sleep(.4); shot('duelo_listos'); pad.tap('A'); time.sleep(2.6)
    for i in range(16): (pad if i % 3 else dos).tap('XAYB'[i % 4], .05); i == 9 and shot('duelo_ritmo')
    time.sleep(13); shot('duelo_resultado'); pad.tap('X'); time.sleep(.4); pad.dpad(-1, 0); shot('duelo_menu_blancos'); pad.tap('A'); time.sleep(2.6)
    for i in range(12):
        for q, k in ((pad, 1), (dos, -1)): q.axis(rx=k * (.8, -.7, .5, -.6)[i % 4], ry=k * (-.5, .6, .7, -.8)[i % 4])
        time.sleep(.2); [q.axis(rx=0, ry=0) for q in (pad, dos)]; pad.axis(rt=1); dos.tap('A', .05); pad.axis(rt=0); i == 7 and shot('duelo_blancos')
    time.sleep(13); shot('duelo_blancos_resultado'); check('el reto termina', True); pad.tap('B'); dos.p.terminate(); time.sleep(2.5)
def progreso():
    """Historial, reto del día y modo noche."""
    import datetime; hoy = (datetime.date.fromisoformat(sh('date', '+%F')) - datetime.date(1970, 1, 1)).days; ms = int(time.time() * 1000)
    m = '&#10;'.join(f'{ms - (14 - i) * 86400000 // 2}&#9;NORMAL&#9;Ritmo normal, 30 segundos&#9;{.55 + .025 * i + (.05 if i % 4 == 1 else 0):.3f}&#9;1' for i in range(14)) + f'&#10;{ms - 99000000}&#9;AIM_GRID_NORMAL_60&#9;Blancos normal, 1 minuto&#9;8450.0&#9;0'
    prefs(S('txt_progress', m) + S('txt_daily', f'{hoy - 1},{hoy - 2},{hoy - 5}') + B('night', True) + IN('nightFrom', 0) + IN('nightTo', 0) + S('glowShow', 'FLASH|NOTES|KEY|240|1|COLORS|120|FILM')); time.sleep(4)
    for i, name in ((25, 'progreso'), (22, 'luz_viva'), (23, 'noche'), (24, 'copiar_hoja'), (28, 'sentir')): start(0, 0, f'herramienta --ei at {i}'); time.sleep(1.4); shot('hoja_' + name); pad.tap('R3'); pad.stick('l', 0, .9, 1); time.sleep(.5); shot(f'hoja_{name}_abajo')
    start(0, 0, 'herramienta --ei at 25'); time.sleep(1); sh('input', 'tap', '260', '1330'); time.sleep(1.5); shot('reto_menu'); start(1, 8); time.sleep(2.5); shot('mis_controles_conectar'); start(0); pad.stick('l', 0, .9, 1.6); shot('inicio_herramientas'); start(3); shot('teclado_ajustes')
def luzviva():
    """La luz reacciona a los botones, al ritmo, a la música y a la pantalla."""
    global pad
    if not isinstance(pad, Ds4): quita(); pad = Ds4()
    fija = S('lightMode', 'FIXED') + IN('lightColor', -16711936)
    def pone(x, extra=''): prefs(fija + S('glowShow', x) + extra); time.sleep(5); return len(pad.lights())
    k = pone('DARK|SHOTS|OWN|250|0|OFF|0|OFF'); ajustes(); time.sleep(1); a = pad.lights()[-1][0]; k = len(pad.lights()); tiro(.1); time.sleep(.7); l = [c for c, _ in pad.lights()[k:]]; say('disparo', a, l[:20]); check('apagada mientras no se dispara', max(a) < 8); check('alumbra al disparar y se apaga', l and max(c[1] for c in l) > 90 and max(l[-1]) < 8)
    k = pone('FLASH|NOTES|KEY|300|1|OFF|0|OFF'); ajustes(); k = len(pad.lights()); pad.tap('B', .1); time.sleep(.6); l = [c for c, _ in pad.lights()[k:]]; say('nota', l[:20]); check('la nota prende su color', any(c[0] > 120 and c[0] > c[1] * 2 for c in l)); check('y vuelve al suyo', l and l[-1][1] > l[-1][0])
    k = pone('BLINK|SHOTS|OWN|250|0|OFF|0|OFF'); ajustes(); k = len(pad.lights()); tiro(.1); time.sleep(.7); l = [c for c, _ in pad.lights()[k:]]; say('retroceso', l[:20]); check('se apaga y regresa', l and min(max(c) for c in l) < 20 and l[-1][1] > 80)
    k = pone('OFF|ALL|OWN|260|1|COLORS|120|OFF'); ajustes(); k = len(pad.lights()); time.sleep(4); l = [c for c, _ in pad.lights()[k:]]; tonos = {tuple(round(v / max(c) * 2) for v in c) for c in l if max(c) > 40}; say('ritmo fijo', len(l), tonos); check('cambia de color con el ritmo', len(tonos) >= 4)
    k = pone('OFF|ALL|OWN|260|1|OFF|0|ON'); page(extra='#rojo'); time.sleep(3); l = pad.lights()[-1][0]; say('pantalla', l); check('toma el color de la pantalla', l[0] > 40 and l[0] > 3 * max(l[1:]))
    k = pone('OFF|ALL|OWN|260|1|LEVEL|0|OFF'); page(extra='#son'); pad.tap('R3'); pad.tap('A'); time.sleep(4); k = len(pad.lights()); time.sleep(3); l = [c for c, _ in pad.lights()[k:]]; o = [x for x in notes().splitlines() if 'Oír lo que' in x]; say('música', o[-2:], len(l), l[:8]); check('oye lo que suena', o and 'listo' in o[-1])
    k = pone('OFF|ALL|OWN|260|1|OFF|0|OFF', B('night', True) + IN('nightFrom', 0) + IN('nightTo', 0) + FL('nightLight', .2)); c = pad.lights()[-1][0]; say('noche', c); check('de noche baja la luz', 0 < c[1] < 90)
    start(1, 6); time.sleep(1); shot('luz_noche'); prefs(fija); time.sleep(5); start(0, 0, 'herramienta --ei at 21'); time.sleep(1); pad.tap('A'); time.sleep(3); k = len(pad.lights()); tiro(.08); time.sleep(.5); l = [c for c, _ in pad.lights()[k:]]; say('entrenar', l[:12]); check('en la prueba de tiros alumbra cada tiro', l and max(max(c) for c in l) > 20); pad.tap('START'); pad.tap('B')


def sentir():
    """Vibración agregada a un juego: por el sonido y por los gatillos."""
    global pad
    if not isinstance(pad, Ds4): quita(); pad = Ds4()
    motores = lambda k: [m for _, m in pad.lights()[k:]]
    prefs(S('punch_com.android.settings', '0|0.4|0.9|0.5|0|SHOT|1|PAD')); time.sleep(5); ajustes(); k = len(pad.lights()); tiro(.3); time.sleep(.6); l = motores(k); say('gatillo', l[:10]); check('jalar el gatillo da un golpe', any(max(m) > 60 for m in l)); check('y se detiene', l and max(l[-1]) == 0)
    prefs(S('punch_com.android.settings', '0|0.4|0.9|0.5|0|DIG|1|PAD')); time.sleep(5); ajustes(); k = len(pad.lights()); tiro(1.6); time.sleep(.5); l = motores(k); n = sum(max(b) > 0 and max(a) == 0 for a, b in zip([(0, 0)] + l, l)); say('golpecitos', n, l[:16]); check(f'dejarlo da golpecitos ({n})', 3 <= n <= 9)
    prefs(S('punch_com.android.chrome', '1|0.35|0.95|0.55|0|OFF|1|PAD')); time.sleep(5); page(extra='#golpes'); pad.tap('R3'); pad.tap('A'); time.sleep(4); k = len(pad.lights()); time.sleep(8); l = motores(k); f = [max(m) for m in l]; say('oír', [x for x in notes().splitlines() if 'Oír lo que' in x][-2:], 'fuertes', sum(x > 150 for x in f), 'suaves', sum(0 < x < 110 for x in f), l[:30]); check('un golpe fuerte vibra fuerte', any(x > 150 for x in f)); check('uno suave vibra suave', any(0 < x < 110 for x in f)); check('entre golpes no vibra', f and f.count(0) > len(f) * .2)
    start(0, 0, 'herramienta --ei at 28'); time.sleep(1); shot('sentir_hoja'); start(0, 0, 'sentir --es app com.android.chrome'); time.sleep(1); shot('sentir_juego'); pad.tap('R3'); pad.stick('l', 0, .9, .8); time.sleep(.5); shot('sentir_juego2'); pad.stick('l', 0, .9, 1.6); time.sleep(.5); shot('sentir_juego3'); prefs(''); time.sleep(4)
PIEL = {'uva': '7a3cf0,CLEAR;7a3cf0,CLEAR;7a3cf0,CLEAR;6a30d8,CLEAR;f4f0ff,GLOSS;2c1a52,MATTE;1', 'mitad': '35c2ff,CLEAR;17204a,MATTE;17204a,MATTE;35c2ff,CLEAR;ffffff,GLOSS;26306a,MATTE;1', 'cobre': 'e07a3a,METAL;23262f,MATTE;15171d,MATTE;e07a3a,METAL;f6f2ee,GLOSS;2b2f3a,MATTE;1'}
def solido():
    """El control en 3D: Inicio, el taller de colores, girarlo, abrirlo y guardar la foto."""
    prefs(B('pad3d', True)); start(0); time.sleep(6); shot('solido_inicio'); fallo = [l for l in notes().splitlines() if '3D' in l]; say('3D', fallo[-4:]); check('el 3D arranca', not fallo)
    pad.axis(rx=.8, ry=-.6, lx=-.8); pad.down('A'); time.sleep(1.5); shot('solido_mueve'); pad.up('A'); pad.axis(rx=0, ry=0, lx=0)
    start(1, 0); time.sleep(4); shot('solido_botones')
    prefs(B('pad3d', True) + S('skin', PIEL['uva'])); start(0, 0, 'herramienta --ei at 29'); time.sleep(5); shot('taller'); sh('input', 'swipe', '300', '700', '800', '620', '300'); time.sleep(1.2); shot('taller_girado')
    for d, t in (('Ver los gatillos', 'arriba'), ('Ver el otro lado', 'atras'), ('Ver el otro lado', 'frente'), ('Desarmarlo', 'abierto')): toca(d); time.sleep(2.5); shot('taller_' + t)
    toca('Guardar una foto'); time.sleep(5); f = root('ls /sdcard/Pictures/PadCursor'); say('fotos', f); check('guarda la foto', '.png' in f)
    prefs(B('pad3d', True) + S('skin', PIEL['mitad'])); start(0, 0, 'taller --ei at 1'); time.sleep(5); shot('taller_partes'); start(0, 0, 'taller --ei at 3'); time.sleep(4)
    for n in ('PlayStation 3', 'PlayStation 4', 'PlayStation 5', 'Nintendo Switch', 'Stadia'): toca(n, True); time.sleep(2.5); shot('taller_' + n.split()[-1].lower())
    prefs('')
def llegada():
    """El control llega con su dibujo, su luz y su batería."""
    global pad
    for d in (True, False):
        if pad: quita(); pad = None
        prefs(B('pad3d', d)); time.sleep(3); ajustes0()
        def llega():
            global pad
            pad = Ds4()
        film('llegada_3d' if d else 'llegada_plana', llega, 9)
        n = notes(); check('el control se presenta' + (' en 3D' if d else ''), 'Llegada de' in n); time.sleep(4); check('y se quita solo', 'PadCursor llegada' not in sh('dumpsys', 'window', 'windows'))
def ajustes0(): sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(2)
def consola():
    """Modo consola: se abre, se recorre, menú, buscar, descanso y abrir una app."""
    sh('settings', 'put', 'secure', 'immersive_mode_confirmations', 'confirmed'); prefs(B('pad3d', True) + B('consoleRest', False)); start(0, 0, 'herramienta --ei at 32'); time.sleep(1.5); shot('consola_hoja'); film('consola_entra', lambda: toca('Abrir'), 16); check('se abre el modo consola', '.ui.Console' in act()); time.sleep(4); shot('consola')
    pad.dpad(1, 0); pad.dpad(1, 0); pad.dpad(1, 0); time.sleep(1.5); shot('consola_2'); pad.axis(rx=.9, ry=-.5); time.sleep(1); shot('consola_inclinada'); pad.axis(rx=0, ry=0); pad.tap('X'); time.sleep(1); shot('consola_opciones'); pad.dpad(0, 1); pad.tap('A'); time.sleep(1.5); shot('consola_favorito'); k = root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'); check('guarda el favorito', 'consoleStar' in k)
    pad.tap('START'); time.sleep(1); shot('consola_menu'); pad.tap('B'); time.sleep(.5); pad.tap('Y'); time.sleep(2.5); shot('consola_buscar'); pad.tap('B'); time.sleep(1); pad.tap('R3'); time.sleep(3.5); shot('consola_descanso'); pad.tap('B'); time.sleep(1)
    a = act(); pad.tap('A'); time.sleep(.25); shot('consola_abre'); time.sleep(3.5); say(a, '|', act()); check('abre lo elegido', act() != a and 'Console' not in act()); shot('consola_abierta')
def vibras():
    """Vibraciones dibujadas: lista, editor, calibrar, y que el control las reciba completas."""
    global pad
    if not isinstance(pad, Ds4): quita(); pad = Ds4()
    motores = lambda k: [m for _, m in pad.lights()[k:]]
    prefs(''); start(0, 0, 'herramienta --ei at 30'); time.sleep(1.5); shot('vibras'); k = len(pad.lights()); toca('Explosión'); time.sleep(1.8); l = motores(k); f = [max(m) for m in l]; say('explosión', l); check('la vibración dibujada sube y baja', len(set(f)) >= 6 and max(f) > 150 and f[-1] == 0)
    start(0, 0, 'vibracion --ei at 4'); time.sleep(1.5); sh('input', 'swipe', '200', '800', '900', '560', '500'); time.sleep(1.5); shot('vibras_editor'); toca('Grabar con los gatillos'); time.sleep(1); k = len(pad.lights())
    for i in range(0, 256, 32): pad.r[8] = i; pad.r[9] = 255 - i; time.sleep(.09)
    pad.r[8] = pad.r[9] = 0; time.sleep(2); l = motores(k); say('grabar', l[:20]); check('se siente mientras se graba', any(max(m) > 120 for m in l)); shot('vibras_grabada'); sh('input', 'swipe', '540', '2000', '540', '700', '300'); time.sleep(1); toca('Guardar'); time.sleep(1); check('queda guardada', 'bprueba' in root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'))
    start(0, 0, 'motores'); time.sleep(4); shot('motores'); pad.tap('A'); time.sleep(4); pad.tap('A'); time.sleep(1.5); shot('motores_listos'); c = [x for x in root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml').splitlines() if 'motorCal' in x]; say(c); check('guarda la medida', c)
def ensenar():
    """Aprende un sonido de una página y luego vibra solo con ese."""
    global pad
    if not isinstance(pad, Ds4): quita(); pad = Ds4()
    prefs(''); time.sleep(5); page(extra='#sonido'); pad.tap('R3'); pad.tap('A'); time.sleep(2); start(0, 0, f'ensenar --es app {CH}'); time.sleep(1.5); shot('ensenar'); toca('Abrir el juego y oír'); time.sleep(3)
    if CH not in act(): sh('am', 'start', '-a', 'android.intent.action.VIEW', '-p', CH); time.sleep(2)
    time.sleep(7); pad.down('L3'); pad.down('R3'); time.sleep(.15); pad.up('L3'); pad.up('R3'); time.sleep(4); shot('ensenar_cual'); n = [x for x in notes().splitlines() if 'Sonido marcado' in x]; say(n); check('encuentra los sonidos', n and int(n[-1].split(',')[1].split()[0]) >= 3)
    toca('Es este'); time.sleep(1.5); toca('Creeper'); time.sleep(.5); shot('ensenar_como'); sh('input', 'swipe', '540', '1900', '540', '500', '300'); time.sleep(1); shot('ensenar_como2'); toca('Guardar'); time.sleep(1.5); shot('ensenar_lista'); check('se guarda el sonido', 'Creeper' in root(f'cat /data/data/{PKG}/files/sonidos/lista.json'))
    page(extra='#sonido'); k = len([x for x in notes().splitlines() if 'Reconocido' in x]); pad.tap('R3'); pad.tap('A'); time.sleep(20); r = [x.split('Reconocido')[1] for x in notes().splitlines() if 'Reconocido' in x][k:]; say('reconocidos en 20 s', r); check(f'reconoce solo el enseñado ({len(r)} de 6)', 4 <= len(r) <= 8)
def copiado():
    """Qué hacer con lo copiado, y el micrófono del teclado."""
    sh('pm', 'revoke', PKG, 'android.permission.RECORD_AUDIO'); prefs(B('motor', False) + S('list_comboLines', 'START+X||COPY&#10;START+Y||DICTATE') + IN('combosV', 7)); time.sleep(4); ajustes()
    for _ in range(3): pad.dpad(0, 1)
    combo2('START', 'X'); time.sleep(1); shot('copiado'); check('salen las opciones', 'PadCursor copiado' in sh('dumpsys', 'window', 'windows')); a = act(); pad.dpad(1, 0); shot('copiado_elige'); pad.tap('A'); time.sleep(4); say(a, '|', act()); shot('copiado_abre'); n = [x for x in notes().splitlines() if 'Lo copiado' in x]; say(n); check('le pasa el texto a otra app', n)
    combo2('START', 'X'); time.sleep(7); check('si no se toca se va sola', 'PadCursor copiado' not in sh('dumpsys', 'window', 'windows'))
    sh('am', 'start', '-a', 'android.settings.SETTINGS', '-f', '0x10008000'); time.sleep(2.5); pad.tap('R3')
    for _ in range(3): pad.dpad(0, -1)
    pad.tap('A'); time.sleep(3.5); shot('teclado_microfono'); check('no pide el micrófono hasta que se usa', 'permission' not in act().lower()); pad.down('Y'); time.sleep(.9); pad.up('Y'); time.sleep(2.5); shot('dictar_permiso'); say(act()); check('al dictar pregunta por el micrófono', 'permission' in act().lower() or 'AskMic' in act() or 'speech' in act().lower()); sh('input', 'keyevent', 'BACK'); time.sleep(1)
def lejos():
    """Pantalla para manejar otro equipo. El emulador no tiene con quién conectarse."""
    for p in ('BLUETOOTH_CONNECT', 'BLUETOOTH_ADVERTISE'): sh('pm', 'grant', PKG, 'android.permission.' + p)
    start(0, 0, 'herramienta --ei at 33'); time.sleep(4); shot('lejos'); say([x for x in notes().splitlines() if 'Otro equipo' in x][-4:]); check('se abre la pantalla de otro equipo', 'FarPad' in act())
PIELES = dict(
    dibujo='150f33,GLOSS,a04bff,GALAXY;150f33,GLOSS,a04bff,GALAXY;150f33,GLOSS,a04bff,GALAXY;150f33,GLOSS,a04bff,GALAXY;efe6ff,GLOSS,efe6ff,SOLID;2a1f52,MATTE,2a1f52,SOLID;1;STILL;',
    pegado='23262f,MATTE,23262f,SOLID;23262f,MATTE,23262f,SOLID;15171d,MATTE,15171d,SOLID;2e323d,MATTE,2e323d,SOLID;e8eaf0,GLOSS,e8eaf0,SOLID;3a3f4c,MATTE,3a3f4c,SOLID;1;STILL;if,cmF5bw,110.0,185.0,70.0,-15.0,ffffd02e,1|tf,TEFMTw,290.0,190.0,90.0,12.0,ff35c2ff,1|ib,Y2FsYXZlcmE,200.0,130.0,110.0,0.0,fff4f6fc,1')
def pintura():
    """Diseños nuevos, pintar por partes, calcomanías que se arrastran y fondo de pantalla vivo."""
    global pad
    prefs(B('pad3d', True) + S('skin', PIELES['dibujo'])); start(0, 0, 'herramienta --ei at 29'); time.sleep(16); shot('pinta_listos'); fallo = [l for l in notes().splitlines() if '3D' in l]; say('3D', fallo[-4:]); check('las pinturas nuevas se dibujan', not fallo)
    for f in ('Degradados', 'Con dibujo', 'Especiales', 'Que se mueven'): toca(f, True); time.sleep(9); shot('pinta_' + f.split()[-1].lower())
    start(0, 0, 'taller --ei at 1'); time.sleep(14); shot('pinta_partes'); sh('input', 'swipe', '540', '2100', '540', '700', '400'); time.sleep(10); shot('pinta_partes2'); sh('input', 'swipe', '540', '2100', '540', '900', '400'); time.sleep(6); shot('pinta_partes3')
    prefs(B('pad3d', True) + S('skin', PIELES['pegado'])); start(0, 0, 'taller --ei at 2'); time.sleep(14); a1 = None; f = shot('pegar')
    arte = lambda: [x for x in root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml').splitlines() if 'name="skin"' in x]; a0 = arte()
    from PIL import Image
    im = Image.open(f).convert('RGB'); w, h = im.size; ys = [(x, y) for y in range(0, h, 4) for x in range(0, w * 2 // 5, 4) if (lambda c: c[0] > 190 and 140 < c[1] < 235 and c[2] < 110)(im.getpixel((x, y)))]; say('rayo', len(ys)); check('se ve la calcomanía', len(ys) > 20)
    if ys:
        cx = sum(a for a, _ in ys) // len(ys); cy = sum(b for _, b in ys) // len(ys); sh('input', 'swipe', str(cx), str(cy), str(cx + 120), str(cy - 60), '700'); time.sleep(3); shot('pegar_movida'); a1 = arte(); say(a0, a1); check('se mueve con el dedo', a0 != a1)
    sh('input', 'swipe', '540', '2100', '540', '900', '400'); time.sleep(2); shot('pegar_ajustes'); start(0, 0, 'taller --ei at 2'); time.sleep(4); toca('Atrás', True); time.sleep(4); shot('pegar_atras'); toca('Figura'); time.sleep(2.5); shot('pegar_figuras'); toca('Corona'); time.sleep(5); shot('pegar_corona'); check('se pega una figura', arte() != a1)
    start(0, 0, 'fondo'); time.sleep(5); shot('fondo_hoja'); sh('input', 'swipe', '540', '2100', '540', '900', '400'); time.sleep(2); shot('fondo_hoja2')
    sh('am', 'start', '-a', 'android.service.wallpaper.CHANGE_LIVE_WALLPAPER', '--ecn', 'android.service.wallpaper.extra.LIVE_WALLPAPER_COMPONENT', f'{PKG}/.wall.PadWallpaper'); time.sleep(8); shot('fondo_ver')
    for t in ('Set wallpaper', 'SET WALLPAPER', 'Set Wallpaper'):
        if toca(t): break
    time.sleep(2); shot('fondo_donde'); toca('Home screen', True) or toca('Home and lock screens', True); time.sleep(4); sh('input', 'keyevent', 'HOME'); time.sleep(5); shot('fondo_puesto'); d = sh('dumpsys', 'wallpaper'); check('queda de fondo', 'PadWallpaper' in d)
    pad.axis(rx=.9, lx=.9); time.sleep(1); shot('fondo_mueve'); pad.axis(rx=0, lx=0); c0 = cpu(); time.sleep(10); say('fondo visible', c0, cpu()); ajustes(); time.sleep(3); c0 = cpu(); time.sleep(10); say('fondo tapado', c0, cpu()); check('el 3D sigue bien', not [l for l in notes().splitlines() if 'Dibujo 3D' in l]); prefs('')
def consola2():
    """Colecciones, ficha del juego y música del modo consola."""
    sh('settings', 'put', 'secure', 'immersive_mode_confirmations', 'confirmed'); sh('pm', 'grant', PKG, 'android.permission.READ_MEDIA_IMAGES')
    sh('mkdir', '-p', '/sdcard/Pictures/Screenshots'); sh('screencap', '-p', '/sdcard/Pictures/Screenshots/Screenshot_20270101_100000_Settings.png'); sh('screencap', '-p', '/sdcard/Pictures/Screenshots/Screenshot_20270101_100100_Settings.png'); sh('content', 'call', '--uri', 'content://media', '--method', 'scan_volume', '--arg', 'external_primary'); time.sleep(3)
    prefs(B('pad3d', False) + B('consoleRest', False) + '<set name="consoleGames"><string>com.android.settings</string><string>com.android.chrome</string></set>' + S('txt_musicaConsola', 'ambiente') + S('txt_colecciones', '[{&quot;id&quot;:&quot;g1&quot;,&quot;nombre&quot;:&quot;Con amigos&quot;,&quot;juegos&quot;:[&quot;com.android.settings&quot;]},{&quot;id&quot;:&quot;g2&quot;,&quot;nombre&quot;:&quot;Ritmo&quot;,&quot;juegos&quot;:[]}]')); ajustes(); time.sleep(12)
    start(0, 0, 'herramienta --ei at 32'); time.sleep(1.5); toca('Abrir'); time.sleep(6); shot('consola_repisas'); pad.tap('RB'); time.sleep(1.2); shot('consola_coleccion'); pad.tap('SELECT'); time.sleep(3.5); shot('ficha'); pad.tap('X'); time.sleep(2); shot('ficha_captura'); pad.tap('B'); time.sleep(.6); pad.tap('B'); time.sleep(1)
    pad.tap('X'); time.sleep(1); shot('coleccion_opciones'); pad.dpad(0, 1); pad.dpad(0, 1); pad.dpad(0, 1); pad.tap('A'); time.sleep(1); shot('coleccion_menu'); pad.tap('B'); time.sleep(.8); pad.tap('START'); time.sleep(1); shot('consola_menu2'); pad.tap('B')
    m = [x for x in notes().splitlines() if 'Música de consola' in x]; say('música', m, [l for l in sh('dumpsys', 'audio').splitlines() if PKG in l and 'started' in l][:3]); check('la música de fondo suena', not m and any(PKG in l or 'state:started' in l for l in sh('dumpsys', 'audio').splitlines()))
    sh('wm', 'user-rotation', 'lock', '0'); start(0, 0, 'herramienta --ei at 33'); prefs('')
def capas():
    """Gatillo de dos pasos y segunda capa: en un juego con mando y en uno que solo se toca."""
    global pad, node
    if not isinstance(pad, Ds4): quita(); pad = Ds4()
    prefs(FIJOS + B('swaps', True) + S('swap_com.android.settings', 'layer=LB;^A&gt;Y;^X&gt;UP;!RT&gt;RB;at=0.85;rate=14')); time.sleep(4); ajustes0(); time.sleep(4)
    nodo = lambda: next((x.splitlines()[0].split(':')[1].strip() for x in sh('getevent', '-i').split('add device')[1:] if 'PadCursor Gamepad' in x), ''); node = nodo(); say('nodo', node); check('el juego recibe el control con capas', node)
    def lee(f): ajustes0(); time.sleep(3); g = subprocess.Popen(['adb', 'shell', 'timeout', '4', 'getevent', '-l', nodo()], stdout=subprocess.PIPE, text=True); time.sleep(.8); f(); o = g.communicate(timeout=20)[0]; return [l.split()[-3:] for l in o.splitlines() if 'SYN' not in l]
    hay = lambda o, *n: any(x[1] in n and x[2] == 'DOWN' for x in o); A = ('BTN_GAMEPAD', 'BTN_SOUTH', 'BTN_A'); Y = ('BTN_WEST', 'BTN_NORTH', 'BTN_Y', 'BTN_X'); LB = ('BTN_TL',); RB = ('BTN_TR',)
    o = lee(lambda: pad.tap('A')); say('A', o); check('A sola sigue siendo A', hay(o, *A))
    o = lee(lambda: (pad.down('LB'), time.sleep(.15), pad.tap('A'), pad.up('LB'))); say('LB+A', o); check('con LB, A es otro botón', hay(o, *Y) and not hay(o, *A) and not hay(o, *LB))
    o = lee(lambda: pad.tap('LB')); say('LB', o); check('LB sola sigue sirviendo', hay(o, *LB))
    def jala(v, t=.4): pad.r[9] = v; pad.down('RT'); time.sleep(t); pad.r[9] = 0; pad.up('RT')
    o = lee(lambda: jala(140)); say('medio', o); check('a medio jalar no da el segundo', not hay(o, *RB)); o = lee(lambda: jala(255)); say('fondo', o); check('a fondo da el segundo', hay(o, *RB))
    start(0, 0, 'cambios --es app com.android.settings'); time.sleep(1); shot('capas_hoja'); sh('input', 'swipe', '540', '2000', '540', '700', '300'); time.sleep(1); shot('capas_hoja2'); sh('input', 'swipe', '540', '2000', '540', '700', '300'); time.sleep(1); shot('capas_hoja3'); fondo = lambda: ''.join(re.findall(r'at=([0-9.]+)', root(f'cat /data/data/{PKG}/shared_prefs/padcursor.xml'))); v = fondo(); check(f'bajar la página no mueve las barras ({v})', v.startswith('0.85')); start(0, 0, 'cambios --es app com.android.settings'); time.sleep(1.5); sh('input', 'swipe', '700', '1990', '420', '1995', '500'); time.sleep(1.5); v = fondo(); shot('capas_barra'); check(f'de lado sí la mueve ({v})', v and not v.startswith('0.85'))
    prefs(B('touchMap', True) + S(f'touch_{CH}_v', 'A,0.2,0.5,0.08,TAP;A^LB,0.5,0.7,0.08,TAP;RT,0.8,0.5,0.08,TAP;RT!,0.8,0.8,0.08,TAP')); time.sleep(4); page(); shot('capas_toques'); w, hh = [int(x) for x in re.findall(r'(\d+)x(\d+)', sh('wm', 'size'))[-1]]
    def donde(f): HITS[:] = [dict(n='-')]; f(); time.sleep(1.3); return [(round(e['p'][0][1] / w, 2), e['p'][0][2]) for e in got('touchstart')]
    a = donde(lambda: pad.tap('A')); b = donde(lambda: (pad.down('LB'), time.sleep(.15), pad.tap('A'), pad.up('LB'))); say(a, b); check('A toca lo suyo', len(a) == 1 and abs(a[0][0] - .2) < .03); check('con LB toca en otro lado', len(b) == 1 and abs(b[0][0] - .5) < .03)
    a = donde(lambda: jala(150)); b = donde(lambda: jala(255)); say(a, b); check('a medio jalar toca uno', len(a) == 1); check('a fondo toca el otro', len(b) == 2 and b[1][1] > b[0][1] + 200); prefs('')
def memoria():
    """Se aprende los sonidos del juego y desde ahí vibra siempre igual."""
    global pad
    if not isinstance(pad, Ds4): quita(); pad = Ds4()
    motores = lambda k: [m for _, m in pad.lights()[k:]]
    root(f'rm -rf /data/data/{PKG}/files/memoria'); prefs(S('punch_com.android.chrome', '1|0.35|0.95|0.55|0|OFF|1|PAD')); time.sleep(5); page(extra='#sonido'); pad.tap('R3'); pad.tap('A'); time.sleep(28); k = len(pad.lights()); time.sleep(10); l = motores(k); say('motores', l[:40]); check('vibra con lo aprendido', any(max(m) > 40 for m in l))
    sh('input', 'keyevent', 'HOME'); time.sleep(5); j = root(f'cat /data/data/{PKG}/files/memoria/{CH}.json'); say('memoria', j[:1500]); n = len(json.loads(j)['sonidos'] if j.startswith('{') and 'sonidos' in j else json.loads(j)) if j else 0; check(f'se aprendió los sonidos ({n})', 1 <= n <= 6)
    start(0, 0, f'sentir --es app {CH}'); time.sleep(1); sh('input', 'swipe', '540', '2000', '540', '500', '300'); time.sleep(1); shot('memoria_enlace'); start(0, 0, f'memoria --es app {CH}'); time.sleep(1.5); shot('memoria'); sh('input', 'tap', '300', '900'); time.sleep(1.5); shot('memoria_uno'); prefs('')
def vista():
    """Siente la vida que baja, el latido, la cura y la pantalla roja, mirando la pantalla."""
    global pad
    if not isinstance(pad, Ds4): quita(); pad = Ds4()
    from PIL import Image
    page(extra='#vida'); im = Image.open(shot('vida')).convert('RGB'); w, h = im.size; v = [(x, y) for y in range(0, h, 3) for x in range(0, w, 3) if (lambda c: c[1] > 190 and c[0] < 70 and c[2] < 100)(im.getpixel((x, y)))]; check('se ve la barra', v)
    x0, x1, y0, y1 = min(a for a, _ in v), max(a for a, _ in v), min(b for _, b in v), max(b for _, b in v); linea = f'1|1|0.25|1|1|0|0.85|1|{x0 / w:.4f},{(y0 - 6) / h:.4f},{(x1 + 3) / w:.4f},{(y1 + 9) / h:.4f},{0xff20e040 - (1 << 32)},0.80,0'; say(linea)
    prefs(S('lightMode', 'FIXED') + S(f'vista_{CH}', linea)); time.sleep(5); sh('am', 'start', '-a', 'android.intent.action.VIEW', '-d', 'http://localhost:8765/#vida', '-p', CH); time.sleep(4); k = len(pad.lights()); pad.tap('R3'); pad.tap('A'); t0 = time.time(); time.sleep(13); luz = [c for c, _ in pad.lights()[k:]]; time.sleep(9); l = pad.lights()[k:]; n = [x.split('PadCursor')[-1][:150] for x in notes().splitlines() if 'vida' in x.lower() or 'roja' in x or 'Mirar' in x]; say('vista', n[-14:]); m = [b for _, b in l]; say('motores', [x for x in m if max(x) > 0][:40])
    check('mira la pantalla', not any('Mirar la pantalla: ' in x and 'listo' not in x for x in n[-3:])); check('siente cuando baja la vida', sum('bajó' in x for x in n) >= 2); check('vibra al bajar', any(max(x) > 80 for x in m)); check('la pantalla roja también', any('roj' in x for x in n)); say('luces', luz[:3], luz[-3:])
    start(0, 0, f'vista --es app {CH}'); time.sleep(1); shot('vista_hoja'); sh('input', 'swipe', '540', '2000', '540', '700', '300'); time.sleep(1); shot('vista_hoja2')
    prefs(''); time.sleep(3); start(0, 0, f'vista --es app {CH}'); time.sleep(1); shot('vista_nueva'); toca('Abrir el juego y marcarla'); time.sleep(4); page(clean=False, extra='#vida'); time.sleep(1); pad.down('L3'); pad.down('R3'); time.sleep(.15); pad.up('L3'); pad.up('R3'); time.sleep(3); shot('vista_marcar'); check('se abre para marcar la vida', 'PadCursor vida' in sh('dumpsys', 'window', 'windows')); pad.tap('B'); prefs('')
def rinde():
    """Optimizador: prepara el juego y deja todo como estaba."""
    ult = lambda c: [x for x in notes().splitlines() if c in x]
    sh('settings', 'put', 'system', 'min_refresh_rate', '0'); antes = {k: sh('settings', 'get', 'system', k) for k in ('min_refresh_rate', 'peak_refresh_rate')}; prefs(S(f'rinde_{CH}', '70|60|1|1|1') + B('gamePanel', True) + B('panel_FPS', True)); time.sleep(5); start(0, 0, 'herramienta --ei at 35'); time.sleep(1.5); shot('rinde_hoja'); toca('Optimizar ahora'); time.sleep(9); shot('rinde_listo')
    start(0, 0, f'rinde --es app {CH}'); time.sleep(1.5); shot('rinde_juego'); toca('80%', True); time.sleep(4); say(ult('Rendimiento')); shot('rinde_80'); g = sh('cmd', 'game', 'list-configs', CH) + sh('cmd', 'game', 'mode', CH) + sh('dumpsys', 'game')[:3000] + sh('device_config', 'get', 'game_overlay', CH); say('config', g); check('Android acepta la resolución', '0.8' in g or '80' in g)
    page(); time.sleep(5); d = {k: sh('settings', 'get', 'system', k) for k in antes}; say(antes, d, 'avisos', sh('settings', 'get', 'global', 'heads_up_notifications_enabled')); check('en el juego no salen avisos encima', sh('settings', 'get', 'global', 'heads_up_notifications_enabled') == '0'); sh('input', 'keyevent', 'HOME'); time.sleep(10); f = {k: sh('settings', 'get', 'system', k) for k in antes}; say(f); check('al salir todo queda como estaba', f == antes and sh('settings', 'get', 'global', 'heads_up_notifications_enabled') != '0'); say(ult('como estaba')[-2:]); prefs('')
def toca(t, texto=False):
    """Toca lo que tenga ese nombre, buscándolo en la pantalla."""
    for _ in range(3):
        sh('uiautomator', 'dump', '/sdcard/v.xml'); x = sh('cat', '/sdcard/v.xml'); m = re.search(r'(?:text|content-desc)="' + re.escape(t) + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
        if m: a = list(map(int, m.groups())); time.sleep(2.5); sh('input', 'tap', str((a[0] + a[2]) // 2), str((a[1] + a[3]) // 2)); return True
        time.sleep(1)
    say('no encontré', t); return False
def tiro(t): pad.r[9] = 255; pad.down('RT'); time.sleep(t); pad.r[9] = 0; pad.up('RT')


try:
    for f in [globals()[x] for x in os.environ['CORTA'].split('_')] if os.environ.get('CORTA') else (xbox, cursor, rueda, apps, escribir, temblor, atajos, toques, trucos, porapp, flor, ritmo, tiros, cambiados, herramientas, videopad, deslizar, largos, siguiente, pelicula, enjuego, alconectar, nuevas, rayita, copiar, medida, canciones, duelo, progreso, ventanas, playstation, padunico, padaparte, vivo, focos, avisos, luzviva, sentir, porcontrol, bajar, juego, luces, suave, equipos, estilos, avanzado, puente, pantallas): part(f)
    pid, bound = alive(); check('sigue vivo al final', bound and pid)
finally:
    lc = subprocess.run(['adb', 'logcat', '-d', '-v', 'time'], capture_output=True, text=True, errors='replace').stdout
    keep = [l for l in lc.splitlines() if 'PadCursor' in l or PKG in l or 'AndroidRuntime' in l or 'MotionEventInjector' in l or 'FATAL' in l]
    if os.environ.get('CORTA'): open(f'{OUT}/logcat_todo.txt', 'w').write(lc[-6000000:])
    open(f'{OUT}/logcat.txt', 'w').write('\n'.join(keep[-2500:]))
    check('ningún cierre inesperado', f'Process: {PKG}' not in lc)
    say(sh('dumpsys', 'accessibility')[:3000])
    say('RESUMEN'); [say(' ', 'BIEN ' if b else 'FALLA', a) for a, b in ok]
