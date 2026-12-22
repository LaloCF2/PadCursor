# PadCursor

Usa tu control como mouse y teclado en Android, encima de cualquier app. Pensado para no batallar en Samsung DeX, y funciona igual en teléfono, tablet, monitor y TV.

![PadCursor](docs/portada.png)

**Necesita Android 14 o más nuevo.** No pide root y no se conecta a internet.

## Qué hace

- **Cursor** con el joystick derecho: 5 formas, 10 colores, estela, onda al hacer clic, y tamaño y velocidad guardados por pantalla.
- **Clic, arrastrar, clic largo, doble clic y zoom.**
- **Cruceta** que salta de botón en botón.
- **Teclado para el control** en español: acentos, ñ, símbolos, copiar y pegar, y sugerencias que aprenden de ti. Se abre solo al tocar un campo de texto.
- **Rueda de herramientas** con 24 acciones: inicio, recientes, captura, volumen, música, pantalla dividida y más.
- **Pantallas externas:** al conectar un monitor o una TV, el cursor se pasa solo.
- **Pausa automática en juegos**, para que el control quede libre.
- **Todos los botones se pueden cambiar.**

## Botones de inicio

| Botón | Normal | Con el teclado abierto |
|---|---|---|
| Joystick derecho | Mover el cursor | Mover el cursor |
| Joystick izquierdo | Desplazar | Elegir tecla |
| Cruceta | Saltar entre botones | Elegir tecla |
| A | Clic, mantén para arrastrar | Escribir, mantén para acentos |
| B | Atrás | Cerrar |
| X | Clic largo | Borrar |
| Y | Abrir teclado | Espacio |
| LB / RB | Recientes / Notificaciones | Mover dentro del texto |
| LT / RT | Cursor lento / rápido | Símbolos / Clic |
| Presionar joystick izq. / der. | Doble clic / Centrar cursor | Mayúsculas / Mover el teclado |
| Ver / Menú | Inicio / Rueda | Editar / Intro |
| **Menú + Ver** | **Pausar o seguir** | **Pausar o seguir** |

## Activarla

1. Instala el APK y abre PadCursor.
2. Toca **Activar PadCursor** y enciéndela en Accesibilidad.
3. Si Android dice que el ajuste está restringido: información de la app, tres puntos, **Permitir ajustes restringidos**, y vuelve al paso 2.

Usa el permiso de Accesibilidad para leer el control, tocar la pantalla y escribir. Las palabras que aprende se quedan en tu dispositivo y nunca salen de campos de contraseña.

## Compilar

Cada cambio en `main` compila un APK de prueba en **Actions → Compilar APK → Artifacts**. Para publicarlo: *Run workflow* y marca **Publicar en Releases**.

La firma usa los secretos `ANDROID_KEYSTORE` y `ANDROID_KEYSTORE_PASSWORD`.

La rama `desarrollo` prueba la app en un Android virtual con un control simulado y deja las capturas en la rama `capturas`.

---

Hecho por [LaloCF](https://www.youtube.com/@lalo_cf). Íconos de [Material Design Icons](https://pictogrammers.com/library/mdi/) (Apache 2.0) y letra [Rubik](https://github.com/googlefonts/rubik) (OFL).
