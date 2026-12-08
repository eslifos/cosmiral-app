# Publicar Cosmiral en Google Play

Guía para llenar Play Console con lo que ya está preparado en este repositorio. Paquete: `com.cosmiral.app`.

## Lo que ya está listo

| Qué | Dónde |
|---|---|
| Ficha en en-US, es-419 y es-ES: título, descripción corta y larga, novedades | `fastlane/metadata/android/<idioma>/` |
| Ícono 512×512, gráfico destacado 1024×500, banner de TV 1280×720 | `.../<idioma>/images/` |
| 4 capturas de celular (1080×1920) y 3 de TV (1920×1080) por idioma | `.../images/phoneScreenshots`, `tvScreenshots` |
| Paquete firmado (AAB) | `\\192.168.15.10\Respaldos\jellyfin\android\cosmiral-12.4.0-13.aab` |
| Política de privacidad | https://github.com/eslifos/cosmiral/blob/main/PRIVACIDAD.md |

Para volver a hacer los gráficos o las capturas, desde `jellyfin-web`:

```sh
node scripts/marca/play.cjs ../jellyfin-android/fastlane/metadata/android
node scripts/marca/capturas-play.cjs <url-servidor-demo> <usuario> <archivo-con-la-clave> ../jellyfin-android/fastlane/metadata/android [textos.json]
```

Las capturas usan un servidor de demostración con películas libres de la Blender Foundation (CC BY). La atribución está al final de cada descripción.

Puedes subir la ficha a mano (copiar y pegar) o con `fastlane supply --metadata_path fastlane/metadata/android` y una cuenta de servicio de Play Console.

## 1. Cuenta y app

- **Cuenta de desarrollador:** si es personal y nueva, Google exige una **prueba cerrada con al menos 12 personas durante 14 días seguidos** antes de dejarte publicar en producción. Empieza por ahí (paso 6). Las cuentas de organización no tienen ese requisito, pero piden un número D-U-N-S.
- **Crear app:** nombre *Cosmiral*, idioma predeterminado *Español (Latinoamérica) – es-419*, tipo *App*, *Gratis*.
- **Firma:** usa *Firma de apps de Play*, con la opción de subir **tu clave actual** (`cosmic.jks`, alias `cosmic`) con la herramienta PEPK que te da Play Console. Así la versión de Play y el APK de GitHub tienen la misma firma, y quien ya tiene el APK puede actualizar desde Play sin desinstalar. Si dejas que Google genere una clave nueva, esas dos versiones no se podrán actualizar entre sí.

## 2. Configuración de la tienda

- **Categoría:** *Reproductores y editores de video*. *Entretenimiento* también sirve.
- **Etiquetas:** streaming, reproductor de video, servidor multimedia.
- **Correo de contacto:** soportecosmiral@cosmiral.com. Sitio web: https://github.com/eslifos/cosmiral (o cosmiral.com cuando tenga contenido).

## 3. Contenido de la app (Política)

| Sección | Respuesta |
|---|---|
| Política de privacidad | https://github.com/eslifos/cosmiral/blob/main/PRIVACIDAD.md |
| Anuncios | No contiene anuncios |
| Acceso a la app | **Toda o parte de la funcionalidad está restringida.** Hay que darle a Google un servidor y una cuenta de prueba (ver abajo). |
| Público objetivo | 18 años o más; para 13–17 también es aceptable. **No marques menores de 13**: activaría la política de Familias. |
| Apps de noticias | No |
| Rastreo de contactos / salud / finanzas / gobierno | No |
| Clasificación de contenido | Ver abajo |
| Seguridad de los datos | Ver abajo |
| Permisos de servicio en primer plano | Ver abajo |

### Acceso a la app: servidor para revisión

Sin un servidor, quien revisa la app no pasa de la pantalla de conexión y la rechaza. Para eso está **https://demo.cosmiral.com**:

- Contenedor `cosmiral-demo` en el servidor de la nube (`~/docker/demo`), con 4 películas libres de la Blender Foundation en 720p: Big Buck Bunny, Elephants Dream, Sintel y Tears of Steel. También tiene las bibliotecas *Music* (el audio de esas películas como un álbum, para la música en segundo plano), *Books* (*Alice's Adventures in Wonderland*, de Project Gutenberg) y *Photos* (un fotograma de cada película). Los scripts `hacer-musica.sh`, `hacer-libros.sh` y `hacer-fotos.sh` las vuelven a crear.
- La cuenta `review` admite 6 sesiones a la vez. Las sesiones de pruebas que no cierran sesión se quedan en la memoria del servidor aunque se borre su dispositivo: si se llenan, quien revisa no puede entrar. Se limpian reiniciando el contenedor (`docker restart cosmiral-demo`), después de revisar que nadie esté viendo algo.
- Interfaz y metadatos en inglés, para quien revisa. Cuenta `review`, sin permisos de administrador, con los perfiles Emma (infantil), Sam y Max, y dos películas en *Continue watching*.
- Las contraseñas de `review` y del administrador (`admin-demo`) están en `Documentos\Cosmiral\demo-credenciales.txt` y en `~/docker/demo/credenciales.txt` del servidor.
- DNS: registro A `demo` → 51.79.80.142 en Cloudflare, en *Solo DNS* (sin proxy, para no servir video por su red). El certificado HTTPS lo saca y renueva Caddy (Let's Encrypt). Probado el 2026-12-04: web, inicio de sesión, video y WebSocket.

En el formulario, agrega una instrucción con el usuario `review` y su contraseña:

> Open the app, enter `https://demo.cosmiral.com` as the server address, tap Connect and sign in with the username and password below. The demo server only contains open movies from the Blender Foundation (CC BY). Casting requires a Chromecast on the same network.

### Clasificación de contenido (cuestionario IARC)

- Categoría: *Todas las demás apps* (no es un juego).
- Violencia, sexo, lenguaje, drogas y apuestas: **No**. La app no trae contenido propio: muestra lo que hay en el servidor de cada persona.
- ¿Los usuarios pueden interactuar o compartir contenido entre sí? **No**.
- ¿Comparte la ubicación? **No**. ¿Compras digitales? **No**.
- ¿Navegador web o acceso sin restricciones a internet? **No**: solo se conecta al servidor que elige el usuario.

### Seguridad de los datos

Google cuenta como "recopilado" todo lo que sale del aparato, también hacia el servidor propio del usuario. Lo más seguro ante una revisión es declararlo:

- **¿Recopila o comparte datos?** Sí, recopila. No comparte.
- **¿Todos los datos se cifran en tránsito?** **No.** Google Cast sí los cifra, pero el tráfico con el servidor usa HTTP o HTTPS según cómo lo configure cada persona.
- **¿Se puede pedir que se borren?** Sí. Lo hace el administrador del servidor, como explica la sección *Borrar tus datos* de la política. Si pide un enlace, usa el de la política.

| Tipo de dato | Recopilado por | Uso | ¿Obligatorio? |
|---|---|---|---|
| Información personal → Nombre (usuario) | Tu servidor, al iniciar sesión | Funcionalidad de la app, Administración de la cuenta | Sí |
| Actividad en la app → Interacciones con la app (lo que ves, avance) | Tu servidor; también el SDK de Google Cast, de forma anónima | Funcionalidad de la app; Cast: Estadísticas | Sí |
| Actividad en la app → Historial de búsqueda en la app | Tu servidor | Funcionalidad de la app | Sí |
| Info y rendimiento de la app → Diagnóstico | SDK de Google Cast, de forma anónima | Estadísticas | Sí |

Google explica lo de Cast aquí: https://developers.google.com/cast/docs/android_sender/data_disclosure. Allí dice que no se comparte con terceros, que va cifrado y que no se puede desactivar.

### Permisos de servicio en primer plano

La app apunta a Android 16 (targetSdk 36): Play pide justificar cada tipo y un video corto (YouTube o Drive) que muestre la función.

La app solo declara **mediaPlayback**. Desde 12.4.0-11 ya no declara *dataSync*: las descargas son de la web, cifradas dentro de la app, y no usan un servicio en primer plano.

- **mediaPlayback:** la música (y los audiolibros) siguen sonando con la pantalla apagada o con la app en segundo plano, con controles en la notificación. El video se pausa al salir de la app. Video para Play: `Documentos\Cosmiral\videos-play\cosmiral-reproduccion.mp4` (30 s). Muestra cómo se abre el álbum del demo, se toca *Reproducir*, se sale al inicio y se usan los controles de la notificación. Está en YouTube como *no listado*: https://www.youtube.com/watch?v=mOI_-_u7KMg
- Texto sugerido: *"Cosmiral plays music and audiobooks from the user's own media server. Playback keeps going when the user leaves the app or turns off the screen, with play/pause and skip controls in the media notification. The service starts only when the user taps Play and stops when playback stops."*

## 4. TV (Android TV y Google TV)

En *Configuración avanzada → Factores de forma*, agrega **Android TV** y sube el banner de 1280×720 y las capturas de TV. La versión de TV pasa una revisión aparte de calidad para TV: navegación con el control, sin pantallas táctiles obligatorias y banner en el inicio. La app ya declara `leanback` y su banner.

## 5. Versiones

1. **Prueba interna:** sube el AAB y pruébalo en tu celular y en la tele desde Play.
2. **Prueba cerrada:** al menos 12 personas, con sus correos de Google en una lista y el enlace de suscripción. Deben quedar 14 días seguidos.
3. **Producción:** después de esos 14 días, solicita el acceso a producción (Play pregunta cómo fue la prueba) y publica. Puedes empezar con un lanzamiento por fases.

Notas de la versión: `fastlane/metadata/android/<idioma>/changelogs/<versionCode>.txt` (12.4.0-13 → `12040013.txt`).
