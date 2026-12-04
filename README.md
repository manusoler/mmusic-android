# MMusic para Android

Cliente de Navidrome para Android 8.0 o posterior. Introduce la URL base del servidor, incluido el prefijo si está detrás de un proxy (por ejemplo, `https://musica.ejemplo.com/navidrome`), y tus credenciales de Navidrome. Para un servidor en la red local puedes introducir su URL HTTP. La aplicación guarda la conexión cifrada con Android Keystore.

- Navega por artistas y álbumes, o busca artistas, álbumes y canciones. La biblioteca de álbumes se abre en una cuadrícula de portadas. Usa **Lista** para cambiar a una vista compacta. El selector de orden ofrece novedades, álbumes escuchados recientemente y los más escuchados, además del orden alfabético por título o artista. **Buscar** actualiza los resultados al escribir y permite filtrar por canciones, álbumes o artistas para ver más coincidencias. Conserva hasta ocho búsquedas recientes en este móvil cuando pulsas Buscar en el teclado o abres un resultado. Puedes repetirlas o borrarlas desde la pantalla de búsqueda. Al girar el móvil se conservan la pantalla, la búsqueda y la posición de navegación.
- En **Álbumes → Al azar**, Navidrome ofrece hasta 40 canciones de toda la biblioteca o del género que elijas. Puedes reproducir la selección o pedir otra.
- En **Artistas**, usa **A–Z** para saltar a un grupo del índice de Navidrome. Abre la ficha de un artista para ver sus álbumes en cuadrícula o en lista. La vista elegida se comparte con la biblioteca de álbumes. Desde la ficha de un álbum, pulsa el nombre del artista para abrir su catálogo. También puedes mantener pulsada una canción y elegir **Ver álbum** o **Ver artista** cuando estén disponibles.
- Abre **Canciones relacionadas** desde la ficha de un artista, el menú de una canción o **⋯** en el reproductor. MMusic muestra hasta 40 sugerencias de Navidrome basadas en el artista y puedes escucharlas en el orden recibido o en aleatorio.
- **Favoritas** reúne canciones, álbumes y artistas en tres pestañas. Pulsa el corazón junto a una canción o en la ficha de un álbum o artista para guardarlo en Navidrome. Cuando el servidor confirma el cambio, MMusic actualiza la lista abierta. Usa el icono de recarga para ver cambios hechos desde otro cliente.
- En **Favoritas** y dentro de una lista, escribe parte del título, artista o álbum para filtrar las pistas ya cargadas. Puedes reproducir las coincidencias en orden o en modo aleatorio.
- Reproduce un álbum, tus favoritas o una lista de Navidrome en orden o en modo aleatorio. En **Listas** aparecen las listas disponibles para tu cuenta, incluidas las compartidas por el servidor. Mantén pulsada una canción o abre **⋯** en el reproductor y elige **Añadir a una lista** para guardarla en una lista editable de Navidrome o crear una nueva.
- En los álbumes con varios discos, pulsa **Disco 1**, **Disco 2** o el encabezado correspondiente para escuchar solo ese disco, en orden o en aleatorio.
- Abre **Más oídas** para consultar tus 50 canciones con más reproducciones según Navidrome, o elige **Recientes en este móvil** para ver y volver a reproducir las últimas canciones escuchadas en esta app. **Más oídas** reutiliza la clasificación en memoria durante 30 minutos. Puedes actualizarla en cualquier momento con el icono de recarga y seguir consultando los resultados anteriores mientras se actualiza. El historial local se puede consultar sin conexión. Mantén pulsada una pista reciente para abrir su álbum o artista si la app guardó esos datos. La aplicación comunica al servidor las reproducciones que superan la mitad de la canción o dos minutos, lo que suceda primero.
- Mantén pulsada una canción para añadirla al final de la cola o reproducirla justo después de la actual. En **Cola**, pulsa **Pista actual** para volver a la canción que está sonando. Mantén pulsada una pista de la cola para moverla después de la actual, quitarla o abrir su álbum o artista cuando estén disponibles. **Guardar lista** copia toda la cola a Navidrome en el orden que muestra MMusic, incluido el aleatorio si está activo. Cuando Navidrome devuelve la lista creada, puedes abrirla desde la confirmación.
- Al volver a abrir la app puedes retomar la última cola, con la pista, el punto de escucha y el orden aleatorio y el modo de repetición guardados. La música se reanuda al pulsar Reproducir.
- Pulsa el título de la canción para ampliar el reproductor. Desde ahí puedes cambiar la posición, activar el modo aleatorio, repetir una canción o toda la cola y abrir la cola con los iconos de la fila inferior. En pantallas estrechas o con letra grande, el reproductor ampliado coloca los controles de transporte debajo del título y la portada. También puedes pausar y saltar canciones desde la notificación de Android y la pantalla de bloqueo. Los controles multimedia del sistema pueden mostrar la portada de la pista actual y reutilizan la caché de MMusic. **Temporizador** pausa la reproducción después de 15 a 90 minutos, incluso con la pantalla apagada. El reproductor ampliado muestra cuánto tiempo queda, también durante una pausa. En **⋯** puedes marcar la canción actual como favorita o abrir su álbum o artista. Si falla el audio, el minirreproductor muestra el motivo y permite reintentar o seguir con otra pista.
- El icono **Letra de la canción** carga la letra de la pista actual si Navidrome la tiene. Si el servidor devuelve tiempos, MMusic resalta el verso en curso y puedes pulsar un verso para ir a ese punto cuando la pista permite avanzar. Desactiva **Seguir reproducción** para recorrer la letra a tu ritmo.

En **Ajustes → Ahorro de datos** puedes limitar las descargas en redes medidas. Elige un máximo de 96, 128 o 192 kb/s y consulta la estimación de consumo de audio por hora. La app muestra las portadas ya guardadas y puede reutilizar una portada grande como miniatura. El ajuste viene desactivado y, al activarlo, usa 128 kb/s por defecto. Los cambios se aplican al cargar el audio y el consumo efectivo depende de la transcodificación de Navidrome.

## Generar la APK

Instala JDK 17 o 21 y el SDK de Android con la plataforma 35 y Build Tools 35.0.0. Abre el proyecto en Android Studio o indica dónde está el SDK mediante `ANDROID_HOME` o `sdk.dir` en `local.properties`.

```sh
./gradlew :app:assembleDebug
```

En Windows usa `gradlew.bat :app:assembleDebug`. La primera compilación descarga Gradle y las dependencias. La APK de prueba firmada queda en `app/build/outputs/apk/debug/app-debug.apk` y se puede instalar directamente o mediante `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

Si el proyecto está alojado en GitHub, el flujo manual **APK de prueba de MMusic** ejecuta las pruebas, compila, comprueba la firma y deja `MMusic-debug.apk` en la ejecución de Actions durante 14 días. Las APK generadas en ejecuciones distintas pueden llevar firmas de depuración distintas, por lo que Android puede rechazar instalarlas como actualización de la versión anterior.

Para distribuir una versión optimizada, genera una APK de tipo `release` y fírmala con tu propia clave. Esta variante activa la reducción de código y recursos.

## Comprobaciones sin Android

Ejecuta `./tests/check-core.sh` con un JDK 17 o posterior. Las pruebas usan respuestas HTTP simuladas y comprueban la autenticación, las consultas a Navidrome, la paginación, los límites de descarga de portadas y el guardado y orden de la cola. La interfaz, Media3 y el consumo en un dispositivo se comprueban al ejecutar la APK.

## Medir en Android

Con MMusic instalado en un dispositivo conectado por USB, ejecuta `./tests/check-android.sh 3`. La prueba detiene MMusic entre muestras y corta cualquier reproducción activa. Informa del tiempo de arranque de Android, del momento en que el catálogo o el formulario de conexión ya está visible y de la memoria del proceso tras el último arranque. Las portadas pueden terminar de cargar después. Para comparar cambios, usa el mismo dispositivo, la misma cuenta y la misma red.

Con un dispositivo o emulador Android conectado y desbloqueado, ejecuta `./gradlew :app:connectedSmokeAndroidTest` para probar la conexión, el catálogo, la reproducción de un álbum, el modo aleatorio en Favoritas y el guardado de la cola como lista. Se instala una variante con identificador `es.mmusic.android.smoke` y se usa un servidor local de prueba con audio sintético. La variante tiene sus propios datos y credenciales, independientes de tu instalación habitual.

## Rendimiento

Tras cargar álbumes, MMusic guarda hasta 60 títulos por cada orden consultado durante siete días. Si vuelves a un orden que ya usaste, puede mostrar los datos y las portadas guardadas mientras consulta Navidrome. Cuando la página sigue igual, la app evita volver a escribirla en disco durante las primeras 24 horas. Las descargas de portadas nuevas esperan a la respuesta del servidor. Abrir un álbum y reproducir música requiere conexión al servidor.

La interfaz usa vistas nativas recicladas. El catálogo carga álbumes de 60 en 60, solicita la página siguiente cerca del final de la lista y limita el tamaño de la caché de navegación. Las páginas nuevas amplían la lista existente y descartan identificadores de álbum o pista repetidos. Si falla la red, el botón de reintento permite continuar desde la página actual. La clasificación consulta por páginas los contadores de reproducción al abrir **Más oídas** y conserva solo la página activa y las primeras 50 canciones durante el cálculo. La consulta se cancela al salir de la vista. La interfaz descarga hasta dos portadas visibles a la vez, con un límite de 512 KiB por respuesta y una caché de imágenes de 4 MiB en memoria. Los controles de Android solo cargan la imagen de la pista actual y respetan Ahorro de datos. Ambos comparten la caché de disco de 12 MiB y 14 días. Si sales de la pantalla, se cancelan las solicitudes de sus portadas.

Al pasar MMusic a segundo plano, la biblioteca cancela las consultas en curso. Al regresar, vuelve a pedir la página pendiente y conserva las páginas que ya estabas viendo. Las descargas de portadas se desconectan cuando ninguna vista necesita la imagen.

Al abrir la biblioteca, MMusic solo conecta con Media3 si hay una cola activa o guardada. Si la cola está vacía, prepara el reproductor cuando le pides reproducir o encolar una canción. MMusic prepara los metadatos de las colas de más de 64 canciones en un hilo de trabajo. Media3 gestiona la reproducción en segundo plano y prepara el audio con un búfer ajustado para música. La aplicación transmite las canciones desde el servidor y no mantiene copias locales del audio. La barra de progreso solo se actualiza periódicamente cuando el reproductor expandido está visible y el audio está sonando.

Mientras el disco está ocupado, MMusic sustituye las escrituras pendientes de la cola y la posición por las más recientes. Guarda la cola antes de guardar su posición para poder recuperar ambas juntas.
