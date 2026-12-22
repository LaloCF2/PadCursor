# PadCursor

Usa tu control como mouse y teclado en Android, encima de cualquier app. Pensado para no batallar en Samsung DeX, y funciona igual en teléfono, tablet, monitor y TV.

![PadCursor](docs/portada.png)

**Necesita Android 14 o más nuevo.** No pide root y no se conecta a internet.

## Qué hace

- **Cualquier control:** reconoce Xbox, PlayStation 3, 4 y 5, Nintendo Switch, Stadia y genéricos, y muestra su dibujo y sus símbolos. Si Android lee mal alguno, *Enseñarle los botones* lo aprende.
- **Cursor** con el joystick derecho, el pad táctil de PlayStation o inclinando el control. 6 formas, colores, estela, y tamaño y velocidad por pantalla.
- **Teclado para el control** en español, con acentos, símbolos, emojis, frases rápidas y sugerencias. Cinco temas, transparencia, y se acomoda solo para no tapar lo que escribes.
- **Rueda de herramientas** en tres estilos, con el tamaño, el lugar y el contenido que quieras, también apps.
- **Cambiar de app** con la cruceta.
- **Modo juego:** el control queda libre para jugar y el teclado sale solo cuando el juego pide texto.
- **Luz, vibración y batería:** color y efectos de la luz en PlayStation 4 y 5, vibración a tu gusto, nivel de batería y modo ahorro.
- **Pantallas externas:** al conectar un monitor o una TV, el cursor se pasa solo.
- **Cada botón** puede tener una acción al presionarlo y otra al mantenerlo, y cada app puede tener sus propios ajustes.

## Botones de inicio

| Xbox | PlayStation | Normal | Con el teclado abierto |
|---|---|---|---|
| Joystick derecho | Igual | Mover el cursor | Mover el cursor |
| Joystick izquierdo | Igual | Desplazar | Elegir tecla |
| Cruceta | Igual | Saltar entre botones | Elegir tecla |
| A | Cruz | Clic, mantén para arrastrar | Escribir, mantén para acentos |
| B | Círculo | Atrás | Cerrar |
| X | Cuadrado | Clic largo | Borrar |
| Y | Triángulo | Abrir teclado | Espacio |
| LB / RB | L1 / R1 | Cambiar de app / Notificaciones | Mover dentro del texto |
| LT / RT | L2 / R2 | Cursor lento / rápido | Símbolos / Clic |
| Joystick izq. / der. | L3 / R3 | Doble clic / Centrar cursor | Mayúsculas / Acomodar el teclado |
| Ver / Menú | Share / Options | Inicio / Rueda | Editar / Intro |
| **Menú + Ver** | **Options + Share** | **Pausar o seguir** | **Pausar o seguir** |

En los juegos: **Ver + Y** abre el teclado y **Ver + X** trae el cursor.

## Qué puede hacer cada control

| | Xbox | PlayStation 4 y 5 | PlayStation 3 |
|---|---|---|---|
| Conexión | Bluetooth o cable | Bluetooth o cable | Cable |
| Vibración | Sí | Sí | Sí |
| Luz de color | No la abre a las apps | Sí | No tiene |
| Pad táctil y giroscopio | No tiene | Sí | Solo si Android lo lee |

## Activarla

1. Instala el APK y abre PadCursor.
2. Toca **Activar PadCursor** y enciéndela en Accesibilidad.
3. Si Android dice que el ajuste está restringido: información de la app, tres puntos, **Permitir ajustes restringidos**, y vuelve al paso 2.

Usa el permiso de Accesibilidad para leer el control, tocar la pantalla y escribir. Las palabras que aprende se quedan en tu dispositivo y nunca salen de campos de contraseña.

## Compilar

Cada cambio en `main` compila un APK de prueba en **Actions → Compilar APK → Artifacts**. Para publicarlo: *Run workflow* y marca **Publicar en Releases**.

La firma usa los secretos `ANDROID_KEYSTORE` y `ANDROID_KEYSTORE_PASSWORD`.

La rama `desarrollo` prueba la app en un Android virtual con controles de Xbox y de PlayStation 4 simulados y deja las capturas en la rama `capturas`.

---

Hecho por [LaloCF](https://www.youtube.com/@lalo_cf). Íconos de [Material Design Icons](https://pictogrammers.com/library/mdi/) (Apache 2.0) y letra [Rubik](https://github.com/googlefonts/rubik) (OFL).
