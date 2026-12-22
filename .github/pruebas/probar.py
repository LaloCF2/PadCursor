"""Maneja PadCursor en un emulador con un control de Xbox simulado (uinput) y toma capturas."""
import json, re, subprocess, time, os, random, threading, urllib.request
OUT = 'capturas'; PKG = 'com.lalocf.padcursor'
os.makedirs(OUT, exist_ok=True)
log = open(f'{OUT}/pruebas.txt', 'w')
def say(*a): print(*a, flush=True); print(*a, file=log, flush=True)
def sh(*a, **k): return subprocess.run(['adb', 'shell', *a], capture_output=True, text=True, timeout=60, **k).stdout.strip()
n = 0
def shot(name, display=None):
    global n; n += 1
    f = f'{OUT}/{n:02d}_{name}.png'
    with open(f, 'wb') as o: subprocess.run(['adb', 'exec-out', 'screencap', '-p'] + (['-d', display] if display else []), stdout=o, timeout=60)
    say('captura', f)

subprocess.run(['adb', 'root']); time.sleep(3); subprocess.run(['adb', 'wait-for-device'])
say(subprocess.run(['adb', 'install', '-r', 'capturas/app.apk'], capture_output=True, text=True).stdout)
sh('settings', 'put', 'system', 'screen_off_timeout', '1800000'); sh('settings', 'put', 'global', 'hide_error_dialogs', '1')
time.sleep(45); sh('am', 'broadcast', '-a', 'android.intent.action.CLOSE_SYSTEM_DIALOGS'); sh('input', 'keyevent', 'HOME'); time.sleep(3)

class PadSim:
    AX = dict(lx=0, ly=1, rx=2, ry=5, rt=9, lt=10, hx=16, hy=17)
    KEY = dict(A=304, B=305, X=307, Y=308, LB=310, RB=311, SELECT=314, START=315, L3=317, R3=318)
    def __init__(s):
        s.p = subprocess.Popen(['adb', 'shell', 'uinput', '-'], stdin=subprocess.PIPE, text=True)
        st = dict(value=0, minimum=-32768, maximum=32767, fuzz=0, flat=0, resolution=0); tr = dict(st, minimum=0, maximum=1023); ht = dict(st, minimum=-1, maximum=1)
        s.send(dict(id=1, command='register', name='Xbox Wireless Controller', vid=0x045e, pid=0x0b13, bus='bluetooth',
            configuration=[dict(type=100, data=[1, 3]), dict(type=101, data=list(s.KEY.values()) + [316]), dict(type=103, data=list(s.AX.values()))],
            abs_info=[dict(code=c, info=tr if k in ('lt', 'rt') else ht if k in ('hx', 'hy') else st) for k, c in s.AX.items()]))
        time.sleep(3)
    def send(s, d): s.p.stdin.write(json.dumps(d) + '\n'); s.p.stdin.flush()
    def ev(s, *e): s.send(dict(id=1, command='inject', events=[*e, 0, 0, 0]))
    def axis(s, **v):
        e = []
        for k, x in v.items(): e += [3, s.AX[k], int(x * (1023 if k in ('lt', 'rt') else 1 if k in ('hx', 'hy') else 32767))]
        s.ev(*e)
    def stick(s, which, x, y, t): s.axis(**{which + 'x': x, which + 'y': y}); time.sleep(t); s.axis(**{which + 'x': 0, which + 'y': 0}); time.sleep(.25)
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
        s.n = 0; s.finger = 0; s.gyro = (0, 0, 0); time.sleep(2)
        s.on = True; s.t = threading.Thread(target=s.loop, daemon=True); s.t.start(); time.sleep(3)
    def loop(s):
        while s.on: s.send(); time.sleep(.012)
    def send(s):
        with s.lock:
            s.n += 1; r = list(s.r); r[7] = (r[7] & 3) | ((s.n & 63) << 2); ts = (s.n * 2250) & 0xffff; r[10] = ts & 255; r[11] = ts >> 8; r[34] = s.n & 255
            for i, g in enumerate(s.gyro): g &= 0xffff; r[13 + i * 2] = g & 255; r[14 + i * 2] = g >> 8
            r[21] = 0; r[22] = 0x20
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

def start(tab=0, section=0):
    r = subprocess.run(['adb', 'shell', f'am start -W -f 0x10008000 -n {PKG}/.ui.MainActivity --ei tab {tab} --ei section {section}'], capture_output=True, text=True, timeout=90)
    if 'Status: ok' not in r.stdout: say('am start:', r.stdout, r.stderr)
    time.sleep(1.6)
def alive():
    return sh('pidof', PKG), 'Service[label=PadCursor' in sh('dumpsys', 'accessibility')
def service(on):
    sh('settings', 'put', 'secure', 'enabled_accessibility_services', f'{PKG}/{PKG}.service.PadService' if on else '""'); sh('settings', 'put', 'secure', 'accessibility_enabled', '1' if on else '0'); time.sleep(2)
def prefs(text):
    """Escribe ajustes directamente, con la app cerrada."""
    service(False); sh('am', 'force-stop', PKG); d = f'/data/data/{PKG}/shared_prefs'
    open('/tmp/p.xml', 'w').write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>" + text + '</map>')
    subprocess.run(['adb', 'push', '/tmp/p.xml', '/data/local/tmp/p.xml'], capture_output=True)
    sh(f'mkdir -p {d}; cp /data/local/tmp/p.xml {d}/padcursor.xml; chown $(stat -c %u:%g /data/data/{PKG}) {d} {d}/padcursor.xml; chmod 771 {d}; chmod 660 {d}/padcursor.xml; restorecon -R {d}'); service(True)
S = lambda k, v: f'<string name="{k}">{v}</string>'
FL = lambda k, v: f'<float name="{k}" value="{v}" />'
def notes(): return subprocess.run(['adb', 'logcat', '-d', '-s', 'PadCursor:*'], capture_output=True, text=True, errors='replace').stdout
act = lambda: ' '.join(l.strip()[:130] for l in sh('dumpsys', 'activity', 'activities').splitlines() if 'topResumedActivity' in l)

ok = []
def check(name, cond): ok.append((name, bool(cond))); say(('BIEN  ' if cond else 'FALLA ') + name)
def part(f):
    say('---', f.__name__)
    try: f()
    except Exception:
        import traceback; say(traceback.format_exc()); shot('error_' + f.__name__); ok.append((f.__name__, False))

pad = None
def xbox():
    global pad
    start(); shot('sin_activar'); service(True); pad = PadSim(); start()
    pid, bound = alive(); check('el servicio queda conectado', bound); check('reconoce el mando de Xbox', ', XBOX.' in notes())
    pad.axis(rx=.6, ry=.5); time.sleep(.3); shot('inicio_xbox'); pad.axis(rx=0, ry=0)
    for i in range(7): start(1, i); shot(f'control_{i}')
    for i in (2, 3, 4, 5): start(i); shot(f'pagina_{i}')
    start(0); pad.stick('l', 0, .9, 1.6); shot('inicio_abajo')

def rueda():
    sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(3); pad.tap('R3')
    pad.tap('START'); time.sleep(.4); shot('rueda'); pad.axis(rx=.7, ry=-.7); time.sleep(.5); shot('rueda_elegida'); pad.axis(rx=0, ry=0); pad.tap('B')
    pad.stick('r', 1, 1, .6); pad.tap('START'); time.sleep(.4); shot('rueda_en_la_orilla'); pad.tap('B')

def apps():
    for p in ('com.google.android.calendar', 'com.google.android.deskclock'): sh('monkey', '-p', p, '1'); time.sleep(3)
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

def playstation():
    global pad
    pad.p.terminate(); time.sleep(2.5); start(0); shot('sin_control')
    pad = Ds4(); start(0); n = notes(); say([l for l in n.splitlines() if 'Control:' in l][-2:])
    check('reconoce el mando de PlayStation 4', ', PS4.' in n)
    last = [l for l in n.splitlines() if 'Control:' in l][-1]
    for w in ('luz', 'pad', 'giroscopio', 'vibración'): check(f'PS4: Android le lee {w}', w in last)
    say(sh('dumpsys', 'input')[:9000])
    pad.axis(rx=.5, ry=-.4); time.sleep(.4); shot('inicio_ps4'); pad.axis(rx=0, ry=0)
    c = pad.lights(); say('luz', c[-4:]); check('la luz toma el color del cursor (naranja)', any(r > 120 and g < r and b < 60 for (r, g, b), _ in c))
    pad.tap('A'); time.sleep(.3); say('vibración', [m for _, m in pad.lights()][-6:]); check('el mando vibra al hacer clic', any(max(m) > 0 for _, m in pad.lights()))
    for i in (0, 3, 4, 5): start(1, i); shot(f'ps4_control_{i}')
    # Pad táctil: mover, presionar y dos dedos
    sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(3); pad.tap('R3'); shot('pad_antes')
    pad.swipe(400, 300, 1300, 600); pad.swipe(400, 300, 1000, 500); shot('pad_movio')
    pad.swipe(900, 500, 620, 420); shot('pad_regresa')
    a0 = act(); pad.touch(0, 900, 500, True); time.sleep(.1); pad.tap('PAD'); pad.touch(0); time.sleep(1.8); shot('pad_clic'); check('presionar el pad hace clic', 'Clic con el pad' in notes() and act() != a0)
    pad.tap('B'); time.sleep(1); shot('dos_dedos_antes'); pad.swipe(500, 800, 500, 150, .7, two=True); time.sleep(.6); shot('dos_dedos_despues')
    start(2); pad.tap('Y'); time.sleep(.6); shot('ps4_teclado'); pad.tap('B'); pad.tap('START'); shot('ps4_rueda'); pad.tap('B')

def juego():
    prefs('<set name="pausedApps"><string>com.android.settings</string></set>' + S('kbTheme', 'GLASS') + S('wheelStyle', 'BAR') + S('wheelPlace', 'BOTTOM') + S('gyro', 'ALWAYS') + S('dpad', 'APPS') + S('lightEffect', 'RAINBOW') + S('backdrop', 'GRAPE') + '<int name="color" value="-14771231" />')
    sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(2); shot('modo_juego'); time.sleep(1)
    pad.down('SELECT'); time.sleep(.1); pad.tap('Y'); pad.up('SELECT'); time.sleep(.8); shot('teclado_en_juego_por_atajo'); pad.tap('B'); time.sleep(.6)
    n = notes(); check('el atajo abre el teclado en un juego', 'Teclado dentro del juego' in n); check('al cerrarlo, el control vuelve al juego', 'El control vuelve al juego' in n)
    k = n.count('Teclado dentro del juego'); pad.tap('A'); time.sleep(.3)
    sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(3); pad.tap('L3'); sh('input', 'tap', '540', '669'); time.sleep(3)
    shot('teclado_solo_en_juego'); check('el teclado sale solo cuando el juego pide texto', notes().count('Teclado dentro del juego') > k); pad.tap('B'); time.sleep(1); shot('juego_sigue')
    start(3); time.sleep(1); shot('otro_tono_teclado'); start(4); shot('otro_tono_rueda')
    pad.gyro = (0, 2500, 0); time.sleep(.5); pad.gyro = (0, 0, 0); shot('giro_uno'); pad.gyro = (0, -2500, 0); time.sleep(.9); pad.gyro = (0, 0, 0); time.sleep(.3); shot('giro_dos')
    c = {x for x, _ in pad.lights()[-60:]}; say('arcoíris', len(c)); check('la luz cambia de colores sola', len(c) > 8)
    pad.tap('START'); time.sleep(.4); shot('rueda_barra'); pad.dpad(1, 0); shot('rueda_barra_mueve'); pad.tap('B')
    k = notes().count('Abrir '); pad.dpad(1, 0); shot('cruceta_apps'); time.sleep(2.5); check('la cruceta pasa de app sin otro botón', notes().count('Abrir ') > k)

def pantallas():
    prefs(S('kbTheme', 'COLOR') + S('kbShape', 'ROUND') + S('wheelStyle', 'RING') + S('wheelPlace', 'CENTER') + S('style', 'HALO'))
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

try:
    for f in (xbox, rueda, apps, escribir, temblor, playstation, juego, pantallas): part(f)
    pid, bound = alive(); check('sigue vivo al final', bound and pid)
finally:
    lc = subprocess.run(['adb', 'logcat', '-d', '-v', 'time'], capture_output=True, text=True, errors='replace').stdout
    keep = [l for l in lc.splitlines() if 'PadCursor' in l or PKG in l or 'AndroidRuntime' in l or 'MotionEventInjector' in l or 'FATAL' in l]
    open(f'{OUT}/logcat.txt', 'w').write('\n'.join(keep[-2500:]))
    check('ningún cierre inesperado', f'Process: {PKG}' not in lc)
    say(sh('dumpsys', 'accessibility')[:3000])
    say('RESUMEN'); [say(' ', 'BIEN ' if b else 'FALLA', a) for a, b in ok]
