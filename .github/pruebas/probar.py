"""Maneja PadCursor en un emulador con un control de Xbox simulado (uinput) y toma capturas."""
import json, re, subprocess, time, os, random, threading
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

def start(tab=0):
    r = subprocess.run(['adb', 'shell', f'am start -W -f 0x10008000 -n {PKG}/.ui.MainActivity --ei tab {tab}'], capture_output=True, text=True, timeout=90)
    if 'Status: ok' not in r.stdout: say('am start:', r.stdout, r.stderr)
    time.sleep(1.8)
def alive(): 
    pid = sh('pidof', PKG); bound = 'Service[label=PadCursor' in sh('dumpsys', 'accessibility')
    return pid, bound
def ui():
    """Texto y posición de lo que se ve."""
    sh('uiautomator', 'dump', '/sdcard/ui.xml'); return sh('cat', '/sdcard/ui.xml')

ok = []
def check(name, cond): ok.append((name, bool(cond))); say(('BIEN  ' if cond else 'FALLA ') + name)

try:
    start(); shot('inicio_sin_activar')
    sh('settings', 'put', 'secure', 'enabled_accessibility_services', f'{PKG}/{PKG}.service.PadService'); sh('settings', 'put', 'secure', 'accessibility_enabled', '1'); time.sleep(2)
    pad = PadSim(); start()
    pid, bound = alive(); check('el servicio queda conectado', bound)
    say(sh('dumpsys', 'input')[:0] or 'control simulado listo')
    pad.stick('r', .35, -.5, .7); shot('inicio_listo')
    pad.axis(rx=.6, ry=.5); time.sleep(.3); shot('moviendo_con_estela'); pad.axis(rx=0, ry=0)

    # Clic real: ir con la cruceta a la barra de abajo y presionar A
    for _ in range(4): pad.stick('r', 0, 1, .8)
    shot('cursor_abajo'); pad.stick('r', -.25, 0, .5); pad.tap('A'); time.sleep(1); shot('clic_en_barra')

    # Cruceta que salta entre botones y clic
    start(1); shot('pagina_cursor'); pad.tap('R3'); time.sleep(.4)
    for d in [(0, 1), (0, 1), (1, 0)]: pad.dpad(*d)
    shot('cruceta_salta'); pad.tap('A'); time.sleep(.8); shot('cruceta_y_clic')

    # Desplazar
    start(1); pad.tap('R3'); pad.stick('l', 0, .8, 1.2); shot('desplazar_abajo'); pad.stick('l', 0, -.8, .6)
    start(2); shot('pagina_botones')
    start(3); shot('pagina_teclado')

    # Escribir en la búsqueda de la página Pausa
    start(4); shot('pagina_pausa')
    d = ui_xml = None
    pad.tap('START'); time.sleep(.5); shot('rueda'); pad.stick('r', 0, -1, .4); shot('rueda_elegida'); pad.tap('B')
    # Mueve el cursor al campo con la cruceta
    pad.tap('R3'); 
    sh('settings', 'put', 'secure', 'show_ime_with_hard_keyboard', '1')
    start_y = None
    for _ in range(2): pad.dpad(0, -1)
    shot('buscando_campo'); pad.tap('A'); time.sleep(1.4); shot('teclado_abierto_solo')
    # j-u: escribir con el joystick izquierdo, aceptar la sugerencia y poner un acento
    def go(dx, dy, times=1):
        for _ in range(times): pad.dpad(dx, dy)
    go(1, 0, 2); pad.tap('A'); go(0, -1); pad.tap('A'); time.sleep(.5); shot('escribiendo')
    go(0, -1, 2); shot('en_sugerencias'); pad.tap('A'); time.sleep(.5); shot('sugerencia_puesta')
    go(0, 1, 2); pad.down('A'); time.sleep(.7); shot('acentos'); pad.up('A'); time.sleep(.5); shot('acento_puesto')
    pad.tap('X'); pad.tap('L3'); shot('mayusculas'); pad.axis(lt=1); time.sleep(.2); pad.axis(lt=0); time.sleep(.5); shot('simbolos')
    pad.tap('SELECT'); time.sleep(.4); shot('editar'); pad.tap('B'); time.sleep(.6); shot('teclado_cerrado')

    # Pausa automática en una app marcada
    sh('am', 'force-stop', 'com.google.android.calendar'); start(4); pad.tap('R3'); pad.dpad(0, -1); pad.tap('A'); shot('calendario_marcado')
    sh('monkey', '-p', 'com.google.android.calendar', '1'); time.sleep(3); shot('pausa_automatica'); sh('input', 'keyevent', 'HOME'); time.sleep(1.5); pad.stick('r', .4, 0, .3); shot('regresa_solo')

    # En otra app: Ajustes del sistema
    sh('am', 'start', '-a', 'android.settings.SETTINGS'); time.sleep(3); pad.tap('R3'); before = sh('dumpsys', 'window', 'displays')
    pad.stick('l', 0, .9, 1.5); shot('ajustes_desplazado'); time.sleep(1); pad.tap('A'); time.sleep(1.5); shot('ajustes_clic'); pad.tap('B'); time.sleep(1); shot('ajustes_atras')

    # Con temblor de joystick real
    act = lambda: ' '.join(l.strip()[:130] for l in sh('dumpsys', 'activity', 'activities').splitlines() if 'topResumedActivity' in l)
    def ajustes(): sh('am', 'start', '-f', '0x10008000', '-a', 'android.settings.SETTINGS'); time.sleep(2.5); pad.tap('R3'); time.sleep(.3)
    good = 0
    for _ in range(5):
        ajustes(); a0 = act(); pad.dpad(0, 1); pad.shake('r'); time.sleep(.2); pad.tap('A'); time.sleep(1.6); pad.still(); good += act() != a0
    check(f'clic con el joystick temblando ({good} de 5)', good == 5)
    ajustes(); shot('temblor_antes'); pad.shake('l', (0, .75)); time.sleep(1.6); pad.still(); time.sleep(.5); shot('temblor_desplazado')
    good = 0
    for _ in range(5): ajustes(); a0 = act(); pad.dpad(0, 1); pad.tap('A'); time.sleep(1.6); good += act() != a0
    check(f'clic con el joystick quieto ({good} de 5)', good == 5)
    # Arrastrar un deslizador: bajar A, mover con temblor, soltar
    start(1); pad.tap('R3'); 
    for _ in range(4): pad.dpad(0, 1)
    pad.dpad(0, -1); shot('antes_de_arrastrar'); pad.down('A'); time.sleep(.2); pad.shake('r', (-.6, 0)); time.sleep(.5); pad.still(); pad.up('A'); time.sleep(1.6); shot('arrastrado')

    # Pausa con Menú + Ver
    pad.down('START'); pad.down('SELECT'); time.sleep(.15); pad.up('START'); pad.up('SELECT'); time.sleep(.6); shot('pausa'); start(); shot('inicio_pausado')
    pad.down('START'); pad.down('SELECT'); time.sleep(.15); pad.up('START'); pad.up('SELECT'); time.sleep(.6); shot('sigue')

    # Otros tamaños de pantalla
    for name, size, dens in [('tablet', '1600x2560', 320), ('tablet_horizontal', '2560x1600', 320), ('monitor', '1920x1080', 160), ('tv', '3840x2160', 640)]:
        sh('wm', 'size', size); sh('wm', 'density', str(dens)); time.sleep(4)
        for t in ([0, 1] if name != 'monitor' else [0, 1, 2, 3, 4]): start(t); pad.stick('r', .3, .2, .3); shot(f'{name}_{t}')
        pad.tap('Y'); time.sleep(.7); shot(f'{name}_teclado'); pad.tap('B'); pad.tap('START'); shot(f'{name}_rueda'); pad.tap('B')
    sh('wm', 'size', 'reset'); sh('wm', 'density', 'reset'); time.sleep(3)
    sh('cmd', 'uimode', 'night', 'yes'); time.sleep(2)
    for t in range(5): start(t); shot(f'oscuro_{t}')

    # Segunda pantalla
    say(subprocess.run(['adb', 'emu', 'multidisplay', 'add', '1', '1920', '1080', '160', '0'], capture_output=True, text=True).stdout); time.sleep(6)
    start(0); shot('con_segunda_pantalla'); say(sh('dumpsys', 'SurfaceFlinger', '--display-id'))
    ids = re.findall(r'Display (\d+)', sh('dumpsys', 'SurfaceFlinger', '--display-id'))
    top = lambda: [l.strip()[:150] for l in sh('dumpsys', 'activity', 'activities').splitlines() if 'ResumedActivity' in l]
    sh('am', 'start', '--display', '2', '-f', '0x18000000', '-a', 'android.settings.SETTINGS'); time.sleep(4); t0 = top(); say(t0)
    pad.stick('r', -.7, 0, .7); pad.tap('A'); time.sleep(2.5); say(top())
    pad.stick('r', .5, .3, .4)
    for i in ids[1:]: shot('segunda_' + i[-4:], i)
    pid2, bound = alive(); check('sigue vivo al final', bound and pid2 == pid)
except Exception as e:
    import traceback; say(traceback.format_exc()); shot('error')
finally:
    lc = subprocess.run(['adb', 'logcat', '-d', '-v', 'time'], capture_output=True, text=True, errors='replace').stdout
    keep = [l for l in lc.splitlines() if 'PadCursor' in l or PKG in l or 'AndroidRuntime' in l or 'MotionEventInjector' in l or 'FATAL' in l]
    open(f'{OUT}/logcat.txt', 'w').write('\n'.join(keep[-1500:]))
    say(sh('dumpsys', 'accessibility')[:3000])
    say('RESUMEN', ok)
