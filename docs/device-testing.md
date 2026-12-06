# Pruebas en Android

Usar un teléfono físico y auriculares estéreo. Comenzar con volumen bajo. Un emulador sirve para verificar navegación y servicio, pero no representa los efectos disponibles en cada teléfono.

1. Abrir Audiowav después de una instalación limpia. No debe iniciar el servicio automáticamente.
2. Activar el motor y conceder notificaciones si Android lo solicita. Verificar la notificación persistente y el botón Detener.
3. Abrir un archivo estéreo WAV, MP3 o AAC desde el selector. Cancelar el selector debe devolver a la app sin error. Probar también un archivo inválido: debe mostrar un mensaje y permitir abrir otro.
4. Verificar reproducción/pausa, búsqueda, duración y reproducción con pantalla apagada. Probar los botones de la notificación.
5. Cambiar presets y bandas. Comparar motor activado/desactivado con la misma canción. Los controles de bandas deben responder también en dispositivos con diferente número de bandas.
6. Ajustar graves y ganancia gradualmente. Los efectos ausentes o sin control deben aparecer deshabilitados.
7. Probar todos los ambientes de reverb y su mezcla con audio local. En una sesión externa, comprobar la reverb de inserción si el fabricante y Android la permiten; si falla, debe mostrarse el motivo. Comprobar balance izquierdo, centro y derecho con un archivo estéreo conocido.
8. Cambiar volumen y comprobar que cambia el volumen multimedia de Android. No debe modificar el volumen de llamadas.
9. Desconectar auriculares: la reproducción local debe pausarse. Iniciar otra app que tome el foco de audio: Audiowav debe pausar o atenuar según la solicitud y respetar la pérdida permanente de foco.
10. Con el motor activo, iniciar reproducción en una app que anuncie `OPEN_AUDIO_EFFECT_CONTROL_SESSION`. Verificar que sube el contador y que ecualizador/graves/ganancia responden. Luego conceder `DUMP` según el README y probar una app que no anuncie sesiones: debe conectarse automáticamente. Al liberar las pistas debe bajar el contador. Sin sesiones, no deben habilitarse efectos ni mostrarse como conectados.
11. Salir y volver a abrir la interfaz mientras se reproduce: debe reconectarse al servicio. Detener desde la notificación: debe liberar audio y efectos. Abrir de nuevo no debe reiniciar el servicio por sí solo.
12. Reiniciar la app y comprobar la persistencia de presets, bandas, graves, ganancia, balance y reverb. El volumen no se eleva automáticamente al iniciar.
13. Arrastrar continuamente una banda o la mezcla de reverb: los cambios deben aplicarse mientras se mueve el dedo, sin esperar a soltar.
14. Revocar `DUMP`, detener y reactivar el motor: solo deben seguir disponibles las sesiones que otras apps compartan explícitamente.

Registrar modelo, versión Android, ruta de salida y efectos disponibles. El soporte de sesiones externas y de reverb debe validarse por dispositivo.

## DSP externo en vivo (1.4.0)

El usuario confirmó que la prueba de 1.3.0 mostró **Se recibió audio** con YouTube Music RVX. Posteriormente autorizó la captura nueva de 1.4.0 y confirmó **DSP propio · En vivo**. Los diagnósticos del Moto g24 power registraron 7.727.104 fotogramas procesados a 48 kHz durante unos 161 segundos, señal reciente y cero underruns de salida. El mayor bloque DSP observado fue de 14.079 µs; es un máximo de ejecución, no una medición de latencia total. No se guardó PCM.

En esa ejecución, Android rechazó el control del original con `AudioEffect: bad parameter value`; el motor utilizó retorno WET y mantuvo DRY deshabilitado. La continuidad del procesamiento está confirmada por los contadores; la mezcla, el retardo percibido y la equivalencia sonora requieren escucha. La corrección de 1.4.1 usa la arquitectura predeterminada de `DynamicsProcessing` en vez de imponer la variante temporal y añade el paso exacto al error de control.

Después de instalar 1.4.1, el usuario autorizó de nuevo la captura y confirmó **DRY está habilitado**. Con YouTube Music RVX, los diagnósticos registraron `originalMuted=true`, `muteError=null`, señal reciente y 1.382.912 fotogramas procesados en 29,6 segundos. Se observó un underrun de salida, cuyo contador no aumentó entre las lecturas de 15,8 y 29,6 segundos; el máximo de ejecución DSP fue de 4744 µs. AudioFlinger confirmó DynamicsProcessing activo en la sesión del UID de RVX, los efectos nativos de Audiowav desactivados en esa fuente y EQ, graves y ganancia activos en la salida DSP. Quedaron disponibles los doce controles de reverb. Esto confirma la ruta y los parámetros, sin medir el retardo total ni demostrar equivalencia sonora con Fruity.

En el Moto g24 power, la instrumentación de 1.4.0 confirmó atenuación de entrada a −90 dB y restauración a 0 dB con el efecto deshabilitado, sobre una sesión sintética silenciosa inicializada previamente por un observador. La prueba de 1.4.1 pasó también creando primero el control en una sesión nueva sin observador, y luego verificó de nuevo atenuación y restauración. No capturó ni modificó la sesión de YouTube Music. Pasaron 11 pruebas JVM, incluidas la selección de sesiones por UID y la exclusión de DRY del retorno aun en bypass, y 23 pruebas Flutter. El análisis de Dart no informó problemas.

- Activar DSP desde Reverb Studio y aprobar el diálogo Android personalmente. Con señal y salida preparadas deben habilitarse los controles del DSP; DRY únicamente si el original está atenuado con control confirmado.
- Elegir Hall y alternar Reverb Studio y WET para comprobar el cambio audible. Ajustar filtros, predelay, reflexiones y WIDTH. Probar DRY solo si aparece habilitado. Comprobar latencia, sonido duplicado e interrupciones.
- Detener desde la app y la notificación, desactivar Motor de audio, abrir un archivo local, desconectar auriculares y revocar la proyección. Comprobar que la fuente recupera su sonido y no queda una sesión atenuada.
- Repetir tras cambiar de canción o sesión. La salida de Audiowav debe quedar excluida del detector y de la captura.
- Si no se puede atenuar el original, verificar que se mantiene la señal original, el retorno no reproduce DRY incluso en bypass y solo esa perilla permanece deshabilitada.

La instrumentación `check=sourceControl` comprueba atenuación y restauración sobre una sesión sintética silenciosa, sin capturar audio del usuario ni interactuar con otras apps:

```sh
adb shell am instrument -w -e check sourceControl com.audiowav.audiowav.test/com.audiowav.audiowav.DspInstrumentation
```

Los diagnósticos en vivo no guardan PCM:

```sh
adb shell dumpsys activity service com.audiowav.audiowav/.CaptureProbeService
```

## Prueba voluntaria de captura externa (1.3.0)

El usuario confirmó recepción de audio en la prueba con YouTube Music; las demás apps y configuraciones requieren validación propia. No se debe autorizar automáticamente con ADB ni pulsar los diálogos de consentimiento en su lugar. Las pruebas JVM verifican silencio, rechazo de un único clic y niveles/presencia de señal repetida; las pruebas Flutter verifican selección, inicio explícito y detención. Estas pruebas automatizadas no demuestran compatibilidad con una fuente real.

1. Abrir Audiowav por primera vez después de actualizar: no debe iniciarse captura ni aparecer un permiso sin pulsar **Probar 20 segundos**.
2. Reproducir música en la app deseada, volver a Audiowav y elegir exactamente esa variante en **OTRAS APPS → Probar audio de otras apps**.
3. Pulsar el botón y denegar el permiso de audio o cancelar el diálogo de proyección. Debe mostrarse cancelación y no quedar captura activa.
4. Volver a probar y aprobar ambos diálogos personalmente. Debe aparecer la notificación de prueba, un medidor de pico y el tiempo transcurrido; no se debe escuchar una copia ni pausarse deliberadamente la fuente.
5. Con sonido permitido debe detectarse señal en varios bloques. Con la fuente pausada o captura bloqueada, debe informar resultado inconcluso sin afirmar que la fuente está bloqueada de forma definitiva.
6. Detener desde la app, desde la notificación y desde el control Android de proyección. Deben liberarse `AudioRecord` y el token, y retirarse la notificación. Esperar 20 segundos debe detener la prueba automáticamente.
7. Repetir con cada app instalada y confirmar que cada prueba solicita un token nuevo. La autorización no se restaura al reabrir o reiniciar el teléfono. La interfaz debe seguir indicando que aún no se aplica el DSP externo.

## YouTube Music oficial y DSP en vivo (1.7.0)

La fuente oficial es `com.google.android.apps.youtube.music`, identificada como **YouTube Music (oficial)**. RVX conserva su paquete y su etiqueta propios. Sin preferencias guardadas se elige primero la app oficial; una selección guardada o una captura activa mantienen prioridad. Esta actualización refactoriza Audiowav, sin modificar YouTube Music.

El medidor calcula pico y energía en una pasada; la consulta de confirmación devuelve un booleano sin construir un mapa ni calcular dB. Los mapas de diagnóstico se publican como máximo cada 250 ms. El balance se envía solo al aplicar ajustes. `PcmCaptureInput` separa captura de procesamiento y permite probar el mismo hilo con audio generado. El adaptador de producción usa `AudioRecord.READ_BLOCKING`; la salida se prima sin bloquear y luego usa `AudioTrack.WRITE_BLOCKING`. Detener invoca stop/pause para interrumpir I/O, y el propietario libera los recursos. Referencias: [AudioRecord](https://developer.android.com/reference/android/media/AudioRecord), [AudioTrack](https://developer.android.com/reference/android/media/AudioTrack).

`CaptureContinuity` verifica si la señal continúa después de atenuar el original; una vez confirmado, una pausa normal ya no desactiva ese control de forma permanente. La ruta conserva `dspReady` durante pausas y publica `signalRecent=false`; la interfaz informa **Esperando audio** y mantiene los ajustes.

Prueba manual pendiente en el Moto: iniciar primero **Probar 20 segundos** con la app oficial reproduciendo, aprobar el aviso personalmente y confirmar señal. Después activar el DSP con una autorización nueva, comparar WET y filtros, pausar/reanudar y pasar a segundo plano o bloquear la pantalla durante varios minutos. Verificar detención desde la notificación y restauración del original. La recepción previa de RVX no verifica la política de captura de Google: [captura de reproducción en Android](https://developer.android.com/media/platform/av-capture).

La suite de instrumento incorpora un caso de entrada generada para el hilo en vivo, con salida AudioTrack y DSP JNI reales: cambios de parámetros, pausa, reanudación y detención con liberación. No utiliza el micrófono ni una proyección real. Estas pruebas no sustituyen la comprobación de YouTube Music en el teléfono.

Validación del 6 de diciembre de 2026, emulador Android 35 x86_64: 30 pruebas Flutter y 16 JVM aprobadas; análisis de Flutter sin incidencias. La ejecución completa terminó con `All 5 device checks passed`: JNI, hilo en vivo (99.840 fotogramas), WAV estéreo, WAV mono y AAC. El caso en vivo comprobó cambios de parámetros, pausa, reanudación, detención y liberación. Una ejecución aislada también pasó con 68.608 fotogramas. Los archivos registraron 0 underruns antes y después de la búsqueda, y 1–2 al finalizar, sin aumento después de repetir.

Hubo intentos anteriores fallidos: un tiempo de espera del hilo en vivo, sin traza suficiente para atribuir la causa, y un tiempo de inicialización agotado en el codificador AAC de Android al crear el archivo de prueba (`allocate exceeded timeout`). Ambos resultados se conservan como incidencias intermitentes del ensayo; una ejecución posterior aprobada no demuestra estabilidad prolongada. La APK ARM64 Release se compiló, pero aún falta probar captura, escucha y segundo plano con YouTube Music oficial en el Moto.

## Selección de Spotify en Android (1.6.0)

Spotify (`com.spotify.music`) ya pertenece a la lista de paquetes consultables y a la captura limitada por UID. Esta versión corrige la discrepancia entre el selector inferior y el acceso directo de Reverb Studio: ambos comparten la fuente, la guardan y dejan de priorizar RVX sobre una elección explícita. Añade **App de origen** directamente en Reverb Studio. No usa la API web de Spotify ni descarga canciones.

1. Con Spotify instalado en el mismo perfil Android, reproducir una canción. Abrir **Reverb Studio → Otras apps** y elegir **Spotify** en **App de origen**.
2. Comprobar que el selector del panel inferior también dice Spotify y que el botón superior muestra **Activar DSP · Spotify**. Cambiar la selección no debe solicitar permisos, iniciar servicios ni capturar audio.
3. Volver a abrir Audiowav: debe conservar Spotify si sigue instalada, con el motor apagado hasta una acción explícita. Si se desinstala, debe elegir una fuente disponible sin fallar.
4. Pulsar **Probar 20 segundos**, autorizar personalmente y mantener música reproduciéndose. Solo un resultado con señal confirma recepción en esa ejecución. Una prueba anterior de YouTube Music no confirma Spotify.
5. Para procesar, detener la prueba, pulsar **Activar DSP · Spotify** y autorizar una captura nueva. Activar la reverb y comparar WET, filtros y decaimiento. Comprobar DRY únicamente si el control del original se confirma.
6. Cambiar a Spotify y mantener la música varios minutos, después bloquear y desbloquear la pantalla. Registrar error, underruns o cierre si aparece. Detener desde la notificación debe liberar la captura y restaurar el original.

Pasaron 28 pruebas Flutter y el análisis Dart, incluidas selección compartida, inicio explícito, restauración de la elección y alternativa tras desinstalación. Estas comprobaciones no verifican la recepción real de Spotify ni la estabilidad en segundo plano del Moto. Android exige que la app de origen permita la captura según sus políticas: [documentación oficial](https://developer.android.com/media/platform/av-capture).

## DSP local (1.2.0)

1. Abrir un archivo mono o estéreo desde el reproductor. El panel debe indicar `DSP propio · Archivo local` y habilitar PRE DEL, SIZE, L.CUT, H.CUT, DRY y WIDTH.
2. Activar el motor y la reverb. Con WET en cero, DRY debe controlar únicamente la señal original; con DRY en cero se escucha solo el efecto. Bypass debe recuperar la señal original.
3. Comparar un predelay corto y largo, ER y su retardo, filtros y anchura. WIDTH en cero debe hacer mono el retorno, conservando el estéreo original según DRY.
4. Pausar, esperar y reanudar; buscar otra posición, también estando en pausa. La cola anterior no debe reaparecer tras buscar.
5. Dejar terminar el archivo, comprobar la cola y volver a reproducir. Abrir otro archivo y detener el servicio deben liberar la salida anterior.
6. Guardar un preset con filtros, DRY y anchura; comprobarlo tras cerrar y abrir la interfaz.
7. Con audio de otra app y sin archivo abierto, los controles nuevos no deben anunciar soporte externo.

La suite de dispositivo crea archivos de prueba privados, sin capturar audio del usuario. Comprueba el puente JNI con señales conocidas y reproduce WAV mono, WAV estéreo y AAC generado en el teléfono. Comprueba avance, pausa, búsqueda en pausa, reanudación, fin, cola y repetición. La salida de prueba usa ganancia baja.

```sh
cd android
./gradlew assembleDebug assembleDebugAndroidTest testDebugUnitTest -Ptarget-platform=android-arm64
cd ..
adb install -r build/app/outputs/apk/debug/app-debug.apk
adb install -r build/app/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.audiowav.audiowav.test/com.audiowav.audiowav.DspInstrumentation
```

Desde 1.7.0, el resultado esperado incluye `All 5 device checks passed`: añade el hilo de DSP en vivo con entrada generada. Los tiempos máximos por bloque miden tiempo de pared alrededor de la llamada DSP; pueden incluir pausas del planificador. El contador de interrupciones (`underruns`) corresponde a la salida probada. Estas medidas no equivalen a una prueba acústica, una medición completa de latencia ni una comparación con Fruity Reeverb 2.

### Resultado de la versión 1.2.0 en el Moto g24 power

El 16 de octubre de 2026, en Android 14, pasaron las cuatro comprobaciones del dispositivo: el puente JNI aplicó los niveles DRY/WET esperados y el reproductor completó pausa, búsqueda en pausa, reanudación, final con cola y repetición con WAV estéreo, WAV mono y AAC/M4A. Todos los archivos se generaron para la prueba a 48 kHz.

| Archivo | Máximo observado por llamada DSP | Contador al arrancar | Tras buscar | Al terminar | Tras repetir |
| --- | --- | --- | --- | --- | --- |
| WAV estéreo | 2019 µs | 0 | 0 | 1 | 1 |
| WAV mono | 3235 µs | 0 | 0 | 1 | 1 |
| AAC/M4A | 4541 µs | 0 | 0 | 1 | 1 |

Los bloques completos de 1024 muestras representan 21,33 ms a 48 kHz. El contador no aumentó durante el arranque o la búsqueda comprobados; su incremento único coincide con el vaciado de la salida al terminar el archivo, y no volvió a aumentar tras repetir. La salida se llena antes de arrancar para evitar comenzar con un paquete AAC parcialmente recortado por la búsqueda. Estos resultados describen la secuencia ensayada, no garantizan ausencia de interrupciones bajo cualquier carga o ruta de audio.

También pasaron 14 pruebas Flutter, 10 comprobaciones de señales del motor C++ y 4 pruebas JVM. Se compilaron las bibliotecas nativas para ARM64, ARM de 32 bits y x86_64.

Se comprobó además la interfaz instalada con un archivo local de 44,1 kHz: aparecieron los controles PRE DEL, SIZE, DRY, L.CUT, H.CUT y WIDTH. El servicio informó `localDsp=true` y más de cinco millones de muestras estéreo procesadas. Se consultó el estado del motor sin registrar el contenido del archivo.

## Comprobación realizada el 16 de octubre de 2026

En un Moto g24 power con Android 14 se verificó la conexión automática a la sesión de RVX Music mediante DUMP. Sin archivo local abierto, los diagnósticos del motor devolvieron simultáneamente control de ecualizador, graves, ganancia y reverb. Lecturas reales de los efectos: bandas `[400, 200, 200, 400, 900]` mB, graves 469/1000, ganancia activada a 582 mB y reverb activada con decaimiento de 1400 ms. Los valores coincidieron con los ajustes de la interfaz. Esta comprobación valida la conexión y los parámetros del motor; la percepción audible requiere escuchar el equipo.

Consultar los valores aplicados, sin capturar audio:

```sh
adb shell dumpsys activity service com.audiowav.audiowav/.AudioService
```

Si se reinstala la app mientras otra app mantiene una sesión abierta, Android puede conservar temporalmente motores sin cliente y rechazar una conexión nueva. Reiniciar la reproducción/app de música una vez libera esa sesión. Los ajustes posteriores se aplican en vivo sin reiniciar.
