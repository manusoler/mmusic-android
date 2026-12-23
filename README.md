<h1 align="center">MMusic para Android</h1>

<p align="center">
  <strong>Tu biblioteca de Navidrome en el móvil y en el coche.</strong><br>
  Un cliente nativo y ligero para escuchar por streaming la música de tu propio servidor.
</p>

<p align="center">
  <img alt="Android 8.0 o posterior" src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?logo=android&logoColor=white">
  <img alt="Servidor Navidrome" src="https://img.shields.io/badge/servidor-Navidrome-0f766e">
  <img alt="Compatible con Android Auto" src="https://img.shields.io/badge/Android%20Auto-compatible-4285f4">
  <img alt="Interfaz en español" src="https://img.shields.io/badge/idioma-espa%C3%B1ol-c0392b">
</p>

<p align="center">
  <a href="../../releases/latest"><strong>Descargar la APK</strong></a>
  ·
  <a href="#características">Características</a>
  ·
  <a href="#cómo-se-usa">Cómo se usa</a>
  ·
  <a href="#instalación">Instalación</a>
  ·
  <a href="#para-desarrolladores">Para desarrolladores</a>
</p>

---

<p align="center">
  <img src="docs/capturas/albumes.png" alt="Rejilla de álbumes con el minirreproductor y la barra de secciones" width="24%">
  <img src="docs/capturas/reproductor.png" alt="Un álbum con el reproductor desplegado: progreso, temporizador, aleatorio, repetir, cola y letra" width="24%">
  <img src="docs/capturas/artista.png" alt="Página de un artista con sus álbumes y canciones relacionadas" width="24%">
  <img src="docs/capturas/cola.png" alt="Cola de reproducción con la canción actual resaltada" width="24%">
</p>

<p align="center"><sub>Capturas con una biblioteca de prueba generada: los títulos y las portadas no son música real.</sub></p>

MMusic es un cliente de [Navidrome](https://www.navidrome.org/) para Android 8.0 o posterior. Te conectas a tu servidor con tu usuario y contraseña y tienes toda tu colección a mano: álbumes, artistas, listas, favoritas, letras y una cola de reproducción que se conserva entre sesiones. La música se transmite desde el servidor y la app no guarda copias locales del audio.

La app solo se comunica con el servidor que tú le indiques y guarda tus credenciales cifradas en el móvil.

## Características

| | |
|---|---|
| **Biblioteca completa** | Álbumes en cuadrícula de portadas o en lista compacta, artistas con índice A–Z, listas de Navidrome y favoritas en tres pestañas. |
| **Búsqueda al escribir** | Resultados mientras tecleas, filtros por canciones, álbumes o artistas y hasta ocho búsquedas recientes. |
| **Descubrir música** | Selección al azar de toda la biblioteca o de un género, canciones relacionadas con un artista y tus 50 canciones más oídas. |
| **Cola a tu medida** | Añade al final o justo después de la actual, mueve o quita pistas y guarda la cola como lista en Navidrome. Al volver a abrir la app retomas donde lo dejaste. |
| **Reproductor ampliado** | Aleatorio, repetir una canción o toda la cola, temporizador de apagado y letra sincronizada cuando el servidor la ofrece. |
| **Fuera de la app** | Controles en la notificación y la pantalla de bloqueo, con portada. Carátulas también por Bluetooth en los equipos que las admiten. |
| **Android Auto** | Favoritas, álbumes, artistas y listas en la pantalla del coche, con búsqueda y órdenes por voz. |
| **Ahorro de datos** | Límite de 96, 128 o 192 kb/s en redes medidas, con estimación de consumo por hora. |
| **Consulta sin conexión** | Favoritas, más oídas e historial local se pueden consultar aunque Navidrome no responda (para reproducir hace falta conexión). |
| **Privacidad** | La conexión se guarda cifrada con Android Keystore y los datos de la app quedan fuera de las copias de seguridad. |

## Cómo se usa

### Conectar con tu servidor

Introduce la URL base del servidor, incluido el prefijo si está detrás de un proxy (por ejemplo, `https://musica.ejemplo.com/navidrome`), y tus credenciales de Navidrome. Para un servidor en la red local puedes introducir su URL HTTP; en ese caso la app avisa antes de conectar de que, con HTTP, quien comparta la red puede ver lo que escuchas y usar tu cuenta. La aplicación guarda la conexión cifrada con Android Keystore.

### Explorar la biblioteca

- **Álbumes.** La biblioteca de álbumes se abre en una cuadrícula de portadas. Usa **Lista** para cambiar a una vista compacta. El selector de orden ofrece novedades, álbumes escuchados recientemente y los más escuchados, además del orden alfabético por título o artista.
- **Al azar.** En **Álbumes → Al azar**, Navidrome ofrece hasta 40 canciones de toda la biblioteca o del género que elijas. Puedes reproducir la selección o pedir otra.
- **Artistas.** Usa **A–Z** para saltar a un grupo del índice de Navidrome. Abre la ficha de un artista para ver sus álbumes en cuadrícula o en lista. La vista elegida se comparte con la biblioteca de álbumes. Desde la ficha de un álbum, pulsa el nombre del artista para abrir su catálogo. También puedes mantener pulsada una canción y elegir **Ver álbum** o **Ver artista** cuando estén disponibles.
- **Canciones relacionadas.** Ábrelas desde la ficha de un artista, el menú de una canción o **⋯** en el reproductor. MMusic muestra hasta 40 sugerencias de Navidrome basadas en el artista y puedes escucharlas en el orden recibido o en aleatorio.
- **Varios discos.** En los álbumes con varios discos, pulsa **Disco 1**, **Disco 2** o el encabezado correspondiente para escuchar solo ese disco, en orden o en aleatorio.

Al girar el móvil se conservan la pantalla, la búsqueda y la posición de navegación.

### Buscar

Busca artistas, álbumes y canciones. **Buscar** actualiza los resultados al escribir y permite filtrar por canciones, álbumes o artistas para ver más coincidencias. Conserva hasta ocho búsquedas recientes en este móvil cuando pulsas Buscar en el teclado o abres un resultado. Puedes repetirlas o borrarlas desde la pantalla de búsqueda.

### Favoritas y listas

- **Favoritas** reúne canciones, álbumes y artistas en tres pestañas. Pulsa el corazón junto a una canción o en la ficha de un álbum o artista para guardarlo en Navidrome. Cuando el servidor confirma el cambio, MMusic actualiza la lista abierta. Usa el icono de recarga para ver cambios hechos desde otro cliente.
- MMusic guarda en el móvil una vista de hasta 400 elementos por pestaña, sujeta al espacio de la caché. Puedes consultarla si Navidrome deja de responder. Para reproducir el audio necesitas conexión con el servidor.
- En **Favoritas** y dentro de una lista, escribe parte del título, artista o álbum para filtrar las pistas ya cargadas. Puedes reproducir las coincidencias en orden o en modo aleatorio.
- Reproduce un álbum, tus favoritas o una lista de Navidrome en orden o en modo aleatorio. En **Listas** aparecen las listas disponibles para tu cuenta, incluidas las compartidas por el servidor.
- Mantén pulsada una canción o abre **⋯** en el reproductor y elige **Añadir a una lista** para guardarla en una lista editable de Navidrome o crear una nueva.

### Más oídas e historial

Abre **Más oídas** para consultar tus 50 canciones con más reproducciones según Navidrome, o elige **Recientes en este móvil** para ver y volver a reproducir las últimas canciones escuchadas en esta app.

- **Más oídas** guarda la última clasificación en el móvil y la reutiliza durante seis horas, incluso al volver a abrir la app. Después, muestra la copia mientras consulta el servidor. Puedes forzar una actualización con el icono de recarga y seguir consultando la copia si Navidrome no responde.
- El historial local se puede consultar sin conexión. Mantén pulsada una pista reciente para abrir su álbum o artista si la app guardó esos datos.
- La aplicación comunica al servidor las reproducciones que superan la mitad de la canción o dos minutos, lo que suceda primero.

### La cola

- Mantén pulsada una canción para añadirla al final de la cola o reproducirla justo después de la actual.
- En **Cola**, la cabecera muestra tu posición y el modo de reproducción. Las pistas se numeran en el orden en que se reproducirán. Pulsa **Ir a la actual** para volver a la canción que está sonando.
- Mantén pulsada una pista de la cola para moverla después de la actual, quitarla o abrir su álbum o artista cuando estén disponibles.
- **Guardar lista** copia toda la cola a Navidrome en el orden que muestra MMusic, incluido el aleatorio si está activo. Cuando Navidrome devuelve la lista creada, puedes abrirla desde la confirmación.
- Si eliges una cola grande, puedes cancelar su preparación desde el minirreproductor y seguir con la cola actual.
- Al volver a abrir la app puedes retomar la última cola, con la pista, el punto de escucha y el orden aleatorio y el modo de repetición guardados. La música se reanuda al pulsar Reproducir.

### El reproductor

Pulsa el título de la canción para ampliar el reproductor. Desde ahí puedes cambiar la posición, activar el modo aleatorio, repetir una canción o toda la cola y abrir la cola con los iconos de la fila inferior. En pantallas estrechas o con letra grande, el reproductor ampliado coloca los controles de transporte debajo del título y la portada.

- **Notificación y pantalla de bloqueo.** También puedes pausar y saltar canciones desde la notificación de Android y la pantalla de bloqueo. Los controles multimedia del sistema pueden mostrar la portada de la pista actual y reutilizan la caché de MMusic.
- **Temporizador.** Pausa la reproducción al terminar la canción actual o después de 15 a 90 minutos, incluso con la pantalla apagada. El reproductor ampliado muestra cuánto tiempo queda, también durante una pausa.
- **Menú ⋯.** Puedes marcar la canción actual como favorita o abrir su álbum o artista.
- **Letra de la canción.** El icono carga la letra de la pista actual si Navidrome la tiene. Si el servidor devuelve tiempos, MMusic resalta el verso en curso y puedes pulsar un verso para ir a ese punto cuando la pista permite avanzar. Desactiva **Seguir reproducción** para recorrer la letra a tu ritmo.
- **Si algo falla.** Si falla el audio, el minirreproductor muestra el motivo y permite reintentar o seguir con otra pista. Si el servidor está saturado o limita las peticiones, MMusic respeta la espera que indique y limita los reintentos automáticos.

### Resumen de gestos

| Gesto | Dónde | Qué hace |
|---|---|---|
| Pulsar el título de la canción | Minirreproductor | Amplía el reproductor |
| Mantener pulsada una canción | Listas de canciones | Añadir al final de la cola, reproducir después de la actual, añadir a una lista, ver álbum o artista, canciones relacionadas |
| Mantener pulsada una pista | Cola | Moverla después de la actual, quitarla, abrir su álbum o artista |
| Mantener pulsada una pista | Recientes en este móvil | Abrir su álbum o artista |
| Pulsar el corazón | Canción, álbum o artista | Lo guarda como favorito en Navidrome |
| Pulsar un verso | Letra con tiempos | Salta a ese punto de la canción |
| Pulsar el nombre del artista | Ficha de un álbum | Abre el catálogo del artista |
| Pulsar **Disco 1**, **Disco 2**… | Álbum con varios discos | Reproduce solo ese disco |

### Android Auto

MMusic aparece en la pantalla del coche como aplicación de música, con las pestañas **Favoritas**, **Álbumes** (oídos recientemente, novedades y más oídos), **Artistas** y **Listas**.

- Puedes reproducir un álbum o una lista entera, o elegir una canción: la cola continúa con el resto del álbum, la lista, las favoritas o la búsqueda desde la que la elegiste.
- También puedes buscar desde el coche o pedir por voz «pon … en MMusic»: suenan las canciones que coinciden o, si no hay ninguna, el primer álbum que coincida.
- Antes tienes que haber conectado tu servidor en el móvil.
- Android Auto solo muestra las apps instaladas desde Google Play. Para usar una APK instalada a mano, activa el modo de desarrollador de Android Auto (toca varias veces **Versión** en sus ajustes) y marca **Fuentes desconocidas** en la configuración para desarrolladores.

### Portadas fuera de la app

La notificación, la pantalla de bloqueo, Android Auto y los coches o auriculares Bluetooth que admiten carátulas (AVRCP 1.6 con Cover Art) reciben la portada de la canción actual. Solo pueden leerla Android Auto, Bluetooth y los controles multimedia del sistema. Se usa la caché de portadas de MMusic y, con el ahorro de datos activo, no se descargan portadas nuevas. Que el coche muestre la carátula por Bluetooth depende de la radio del coche y de la versión de Android del móvil. Muchos coches solo enseñan el título y el artista.

### Ajustes

**Ahorro de datos.** En **Ajustes → Ahorro de datos** puedes limitar las descargas en redes medidas. Elige un máximo de 96, 128 o 192 kb/s y consulta la estimación de consumo de audio por hora. La app muestra las portadas ya guardadas y puede reutilizar una portada grande como miniatura. El ajuste viene desactivado y, al activarlo, usa 128 kb/s por defecto. Si el Ahorro de datos de Android está activado, MMusic ahorra igual en redes medidas aunque el ajuste esté apagado, con la calidad elegida. Si pasas a una red medida durante una pista que permite avanzar, MMusic vuelve a cargarla con el límite elegido desde el punto de escucha. Puede haber una pausa breve. El consumo efectivo depende de la transcodificación de Navidrome.

**Olvidar este servidor.** En **Ajustes → Olvidar este servidor** se borran del móvil la contraseña, la cola, el historial, las búsquedas recientes y las portadas guardadas, y la app vuelve a la pantalla de conexión. En el servidor no se borra nada; el ajuste de ahorro de datos se conserva.

## Instalación

### Requisitos

- Un móvil con **Android 8.0 (API 26) o posterior**.
- Un servidor **Navidrome** al que puedas acceder desde el móvil, y una cuenta en él.
- La interfaz está únicamente en español.

### Instalar la APK

1. Descarga la APK desde la [última versión publicada](../../releases/latest).
2. Ábrela en el móvil y permite la instalación desde esa fuente cuando Android lo pida. También puedes instalarla desde un ordenador con `adb install -r` seguido de la ruta de la APK.
3. Abre MMusic, escribe la URL de tu servidor, tu usuario y tu contraseña, y pulsa **Conectar**.

Android solo instala una APK nueva como actualización de la anterior si ambas llevan la misma firma. Si prefieres compilarla tú, consulta [Generar la APK](#generar-la-apk).

### Permisos

Ninguno de los permisos que declara MMusic requiere que los concedas a mano: son los necesarios para transmitir música.

| Permiso | Para qué se usa |
|---|---|
| `INTERNET` | Conectar con tu servidor Navidrome y transmitir el audio y las portadas. |
| `ACCESS_NETWORK_STATE` | Saber si la red es medida para aplicar el ahorro de datos, y reintentar cuando vuelve la conexión. |
| `FOREGROUND_SERVICE` y `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Seguir reproduciendo con la app en segundo plano. |
| `WAKE_LOCK` | Mantener activos el procesador y la red mientras suena la música con la pantalla apagada. |

### Privacidad

- La URL, el usuario y la contraseña se guardan cifrados con una clave de Android Keystore.
- Los datos de la app quedan excluidos de las copias de seguridad en la nube y de la transferencia entre dispositivos: credenciales, historial y búsquedas no salen del móvil.
- La portada de la canción actual solo pueden leerla Android Auto, Bluetooth y los controles multimedia del sistema.
- **Olvidar este servidor** borra del móvil la contraseña, la cola, el historial, las búsquedas recientes y las portadas guardadas.
- La APK de uso diario (variante `preview`) no es depurable, así que ni `adb` ni un volcado de memoria pueden leer los datos de la app ni la contraseña del servidor.
- Con una URL HTTP la conexión no va cifrada: úsala solo en una red local de confianza.

## Para desarrolladores

MMusic está escrita en Java, con vistas nativas y [Media3](https://developer.android.com/media/media3) (ExoPlayer y MediaSession) como únicas dependencias de la aplicación. Habla con Navidrome a través de su API compatible con Subsonic.

### Estructura

| Ruta | Contenido |
|---|---|
| `app/src/main/java/es/mmusic/android/` | Código de la app: `MainActivity` (interfaz), `PlaybackService` (reproducción, sesión multimedia y Android Auto), `Navidrome` (cliente de la API), `ArtworkProvider` (portadas para el sistema) y las clases de cola, cachés, historial y ahorro de datos. |
| `app/src/main/res/` | Iconos vectoriales, estilos y la declaración para Android Auto. |
| `app/src/androidTest/` | Pruebas de humo instrumentadas, con un servidor local de prueba. |
| `tests/host/` | Pruebas de la lógica que se ejecutan en el ordenador, sin Android. |
| `scripts/publicar.sh`, `scripts/firma.sha256` | Publicación de versiones desde el equipo y huella pública de la clave de firma. |
| `tests/check-core.sh`, `tests/check-android.sh` | Lanzadores de las pruebas en el ordenador y de las mediciones en un dispositivo. |
| `gradle/verification-metadata.xml` | Sumas SHA-256 de todas las dependencias. |
| `.github/workflows/android-apk.yml` | Flujo manual que ejecuta las pruebas, compila la APK y la deja como artefacto. |

### Generar la APK

Instala JDK 17 o 21 y el SDK de Android con la plataforma 35 y Build Tools 35.0.0. Abre el proyecto en Android Studio o indica dónde está el SDK mediante `ANDROID_HOME` o `sdk.dir` en `local.properties`.

```sh
./gradlew :app:assemblePreview
```

En Windows usa `gradlew.bat :app:assemblePreview`. La primera compilación descarga Gradle y las dependencias. La APK queda en `app/build/outputs/apk/preview/app-preview.apk` y se puede instalar directamente o mediante `adb install -r app/build/outputs/apk/preview/app-preview.apk`. Es la que conviene usar a diario: está optimizada como la de tipo `release` y no es depurable, así que ni `adb` ni un volcado de memoria pueden leer los datos de la app ni la contraseña del servidor.

Sin más ajustes se firma con la clave de depuración del equipo. Para firmarla siempre con la misma clave, y que cada APK nueva se instale como actualización de la anterior, indica tu almacén de claves en las variables de entorno `MMUSIC_KEYSTORE` (ruta), `MMUSIC_KEYSTORE_PASSWORD`, `MMUSIC_KEY_ALIAS` (por defecto `mmusic`) y `MMUSIC_KEY_PASSWORD` (por defecto, la del almacén). La clave nunca se guarda en el proyecto.

### Publicar una versión

`scripts/publicar.sh` publica desde tu equipo: ejecuta las pruebas, compila la APK `preview`, la firma con la clave del proyecto y crea la versión en la forja con la APK (`MMusic.apk`) y la lista de cambios, que sale de los mensajes de commit desde la etiqueta anterior.

```sh
scripts/publicar.sh clave     # una sola vez: crea la clave de firma en .firma/ y anota su huella
scripts/publicar.sh ensayo    # prueba, compila y firma, sin etiquetar ni publicar
scripts/publicar.sh v1.1      # etiqueta, sube y publica la versión 1.1
```

- La clave vive en `.firma/`, que git ignora. **Guarda una copia en un sitio seguro y no la subas a ningún sitio**: sin ella no se pueden publicar actualizaciones de las instalaciones existentes. Su huella pública está en `scripts/firma.sha256`, y el script se niega a publicar una APK firmada con otra clave.
- Antes de publicar, sube `versionCode` y `versionName` en `app/build.gradle` y haz commit: la etiqueta debe coincidir con `versionName`.
- Hace falta un token de la forja con permiso de escritura sobre el repositorio, en la variable `FORJA_TOKEN` o en el fichero `~/.config/publicar/forja-token`.
- Con `ESPEJO_GITHUB_REPO` (`usuario/repositorio`) y `ESPEJO_GITHUB_TOKEN`, la misma versión se repite en GitHub.

`./gradlew :app:assembleDebug` genera una APK depurable solo para desarrollo, en `app/build/outputs/apk/debug/app-debug.apk`.

Gradle comprueba la suma SHA-256 de cada dependencia con `gradle/verification-metadata.xml` y se detiene si alguna no coincide. Al cambiar o actualizar dependencias, regenera ese archivo y revisa el cambio antes de confirmarlo:

```sh
./gradlew --write-verification-metadata sha256 help :app:assembleDebug :app:assembleRelease :app:assemblePreview :app:assembleSmoke :app:assembleSmokeAndroidTest
```

Si el proyecto está alojado en GitHub, el flujo manual **APK de prueba de MMusic** ejecuta las pruebas, compila la variante `preview`, comprueba la firma y que no sea depurable, y deja `MMusic.apk` en la ejecución de Actions durante 14 días. Para que todas las APK lleven la misma firma, guarda como secretos del repositorio `MMUSIC_KEYSTORE_BASE64` (el almacén de claves en Base64), `MMUSIC_KEYSTORE_PASSWORD` y, si hace falta, `MMUSIC_KEY_ALIAS` y `MMUSIC_KEY_PASSWORD`. Sin esos secretos, cada ejecución puede firmar con una clave de depuración distinta y Android puede rechazar instalar la APK nueva como actualización de la anterior.

### Comprobaciones sin Android

Ejecuta `./tests/check-core.sh` con un JDK 17 o posterior. Las pruebas usan respuestas HTTP simuladas y comprueban la autenticación, las consultas a Navidrome, la paginación, los límites de descarga de portadas y el guardado y orden de la cola. La interfaz, Media3 y el consumo en un dispositivo se comprueban al ejecutar la APK.

### Medir en Android

Con MMusic instalado en un dispositivo conectado por USB, ejecuta `./tests/check-android.sh 3`. La prueba detiene MMusic entre muestras y corta cualquier reproducción activa. Informa del tiempo de arranque de Android, del momento en que el catálogo o el formulario de conexión ya está visible y de la memoria del proceso tras el último arranque. Las portadas pueden terminar de cargar después. Para comparar cambios, usa el mismo dispositivo, la misma cuenta y la misma red.

Con un dispositivo o emulador Android conectado y desbloqueado, ejecuta `./gradlew :app:connectedSmokeAndroidTest` para probar la conexión, el catálogo, la reproducción de un álbum, el modo aleatorio en Favoritas y el guardado de la cola como lista. También recorre la biblioteca como lo hace Android Auto, reproduce desde la canción elegida y lee una portada a través del proveedor de carátulas. Se instala una variante con identificador `es.mmusic.android.smoke` y se usa un servidor local de prueba con audio sintético. La variante tiene sus propios datos y credenciales, independientes de tu instalación habitual.

### Rendimiento

Tras cargar álbumes, MMusic guarda hasta 60 títulos por cada orden consultado durante siete días. Si vuelves a un orden que ya usaste, puede mostrar los datos y las portadas guardadas mientras consulta Navidrome. Cuando la página sigue igual, la app evita volver a escribirla en disco durante las primeras 24 horas. Las descargas de portadas nuevas esperan a la respuesta del servidor. Abrir un álbum y reproducir música requiere conexión al servidor.

La interfaz usa vistas nativas recicladas. El catálogo carga álbumes de 60 en 60, solicita la página siguiente cerca del final de la lista y limita el tamaño de la caché de navegación. Las páginas nuevas amplían la lista existente y descartan identificadores de álbum o pista repetidos. Si falla la red, el botón de reintento permite continuar desde la página actual. La clasificación consulta por páginas los contadores de reproducción al abrir **Más oídas** y conserva solo la página activa y las primeras 50 canciones durante el cálculo. La consulta se cancela al salir de la vista. La interfaz descarga hasta dos portadas visibles a la vez, con un límite de 512 KiB por respuesta y una caché de imágenes en memoria de entre 4 y 32 MiB según la memoria del móvil. Los controles de Android solo cargan la imagen de la pista actual y respetan Ahorro de datos. Ambos comparten la caché de disco de hasta 48 MiB y 1536 portadas, que se renuevan tras 14 días. Si sales de la pantalla, se cancelan las solicitudes de sus portadas.

Al pasar MMusic a segundo plano, la biblioteca cancela las consultas en curso. Al regresar, vuelve a pedir la página pendiente y conserva las páginas que ya estabas viendo. Las descargas de portadas se desconectan cuando ninguna vista necesita la imagen.

Al abrir la biblioteca, MMusic solo conecta con Media3 si hay una cola activa o guardada. Si la cola está vacía, prepara el reproductor cuando le pides reproducir o encolar una canción. MMusic prepara los metadatos de las colas de más de 64 canciones en un hilo de trabajo. Media3 gestiona la reproducción en segundo plano y prepara el audio con un búfer ajustado para música. La aplicación transmite las canciones desde el servidor y no mantiene copias locales del audio. La barra de progreso solo se actualiza periódicamente cuando el reproductor expandido está visible y el audio está sonando.

Mientras el disco está ocupado, MMusic sustituye las escrituras pendientes de la cola y la posición por las más recientes. Guarda la cola antes de guardar su posición para poder recuperar ambas juntas.

## Licencia

MMusic se distribuye bajo la licencia **MIT**: consulta [LICENSE](LICENSE).
