# 07 · Pruebas y verificación

## Pruebas automáticas

```bash
# Linux / macOS
./mvnw test                                 # todas
./mvnw test -Dtest=CultivoServiceTest       # una clase

# Windows (PowerShell)
.\mvnw.cmd test                             # todas
.\mvnw.cmd test -Dtest=CultivoServiceTest   # una clase
```

La suite integrada en `src/test/java/com/utp/AgroPiuraIoT/` cuenta con **230 pruebas**
distribuidas en **30 clases** (**230 activas y 0 `@Disabled`**). Siete clases
(`RangoFisicoTest`, `CultivoExcelExporterTest`, `SeguridadC2C3UnitTest`,
`IndicadoresD2D3Test`, `ReporteCultivoExcelExporterTest`, `HistoricoEscalableD1UnitTest` y
`MotorAgronomicoB2A3UnitTest`, **71 pruebas**) son puramente unitarias y corren sin base de
datos; el resto usa la base de datos PostgreSQL configurada y cada prueba corre anotada con
`@Transactional` para revertirse al finalizar sin dejar datos residuales.

| Clase | Pruebas | Estado | Qué cubre |
|---|:---:|:---:|---|
| `AutorizacionWebTest` | 13 | Activas | Recorre plantillas reales con MockMvc: login obligatorio, aislamiento de cultivos, cultivo ajeno/inexistente → 403, colaborador ve pero no administra y puede simular, admin elimina, POST sin CSRF rechazado, umbral invertido, umbral ajeno → 404, histórico con rango invertido, renderizado de dashboard/mapa/alertas y creador como admin |
| `AccesoServiceTest` | 7 | Activas | Asignar acceso por correo y rol, reasignar sin duplicar, quitar acceso, correo o rol inexistente, protección del último administrador (no quitar ni degradar) |
| `CultivoServiceTest` | 8 | Activas | CRUD, detección de cultivos sin administrador, registro de nodos con 4 sensores, creador como admin, eliminación de nodos exclusivos conservando compartidos, errores de nodo inexistente o repetido |
| `AlertasServiceTest` | 11 | Activas | Alerta y notificación fuera de rango, nada dentro de rango ni sin umbral, sin notificaciones duplicadas, marcar leída, contador, episodios B1 (10 lecturas seguidas = 1 alerta y 1 notificación), cierre al volver al rango, cambio directo de dirección y severidad (`leve`/`moderada`/`critica`) por desviación y duración |
| `HistoricoServiceTest` | 6 | Activas | Rango de fechas, sin fechas, rango abierto con un solo extremo, rango invertido, exportación a Excel y resumen estadístico |
| `UmbralServiceTest` | 7 | Activas | Guardar, actualizar sin duplicar, rango inválido, cultivo inexistente, eliminar y validación de límites físicos (`RangoFisico`, B1) |
| `ClimaServiceTest` | 4 | Activas | Clima por ubicación, caché Guava, sin ubicación y proveedor sin datos (usa un cliente falso, sin acceso a red) |
| `UsuarioServiceTest` | 9 | Activas | Clave cifrada con BCrypt, correo duplicado, claves distintas, validaciones de campos vacíos, política de contraseñas seguras (C1) y búsqueda por correo |
| `CultivoExcelExporterTest` | 2 | Activas | Cabecera y filas de cultivos, exportación de lista vacía |
| `DataSeederTest` | 2 | Activas | Usuarios demo sembrados (`admin@agropiura.com`, `colaborador@agropiura.com`) existen y autentican con su rol |
| `AgroPiuraIoTApplicationTests` | 1 | Activa | El contexto completo de Spring Boot arranca y valida el esquema |
| `ViewControllerTest` | 14 | Activas | Cada pantalla pública y protegida renderiza su plantilla Thymeleaf con los atributos de modelo esperados |
| `CultivoControllerTest` | 12 | Activas | Formularios de cultivo, mensajes flash, registro/asignación de nodos (con token mostrado una vez) y exportación a Excel |
| `SecurityControllerTest` | 13 | Activas | Rutas públicas y protegidas, `/api/telemetria` exige token Bearer (401 JSON), login, logout, registro con política de contraseñas, usuario inactivo sin enumeración, bloqueo tras 5 fallos, desbloqueo por tiempo, reinicio de contador y cuentas demo (C1) |
| `UmbralControllerTest` | 7 | Activas | Redirección, listado, edición, guardado, errores de mínimo > máximo, umbral fuera de rango físico y eliminación |
| `AppUserDetailsServiceTest` | 7 | Activas | Carga de usuarios y roles, usuario inactivo deshabilitado, bloqueo temporal vigente y vencido (C1), correo inexistente o vacío |
| `AuditoriaServiceTest` | 4 | Activas | C1: registro de auditoría con usuario y datos completos, usuario nulo con truncado seguro de detalle, resolución por correo y validación de acción/entidad obligatorias |
| `NodoServiceTest` | 4 | Activas | A2: clasificación *En línea* / *Sin conexión* / *Inactivo*, detección de nodo caído con apertura/cierre de `alerta_nodo`, auditoría de gestión sin exponer tokens y bloqueo 403 para colaboradores |
| `NodoTokenServiceTest` | 6 | Activas | A1: generación de token seguro de 43 caracteres, guardado solo de hash BCrypt, rechazo de tokens inválidos/ajenos/vacíos, nodo sin token, regeneración invalida el anterior y cero exposición en logs |
| `TelemetriaServiceTest` | 6 | Activas | A1: lectura válida guarda y actualiza `ultima_conexion`, límites físicos inclusivos, lectura imposible rechazada con log de falla de sensor, lote mixto, tipo de sensor ausente en el nodo y nodo inexistente |
| `TelemetriaControllerTest` | 12 | Activas | A2: reactivada con autenticación Bearer stateless; cubre 401 sin token/inválido, 403 nodo inactivo, invalidación al regenerar, lecturas normales y fuera de rango, lote mixto, lectura imposible, `idDispositivo` ajeno (400), sensor inexistente (404), payload vacío (400) y convivencia sin romper login ni CSRF web |
| `LecturasDuplicadasTest` | 5 | Activas | A3: reenvío de lote sin duplicar lecturas ni alertas, duplicado dentro del mismo lote, misma fecha en otro sensor permitida, lecturas sin `fechaHora` y restricción única `uq_lecturas_sensor_fecha` en BD |
| `RangoFisicoTest` | 6 | Activas | A1: rangos físicos por tipo de sensor, límites inclusivos, normalización de nombre, tipos desconocidos y valores nulos (unitaria, sin BD) |
| `ValidacionAgronomicaTest` | 9 | Activas | B3: 5 escenarios agronómicos sobre mango (sequía, exceso de riego, ola de calor, sensor dañado y nodo caído) más episodios, severidad y recomendaciones B2 — 9/9 activas (ver [13-reglas-agronomicas.md](13-reglas-agronomicas.md)) |
| `SeguridadC2C3UnitTest` | 18 | Activas | C2/C3: perfil, cambio de contraseña, bloqueo de desactivación del último administrador, auditoría en uso, protección IDOR al asignar nodos y validación O(1) de tokens `ap_<id>_<secreto>` (unitaria, sin BD) |
| `PerfilActividadSeguridadTest` | 5 | Activas | C2/C3: MockMvc de `/perfil`, `/cultivos/{id}/actividad` (admin 200 vs colaborador/ajeno 403), desactivación de cuenta e invalidación de sesión, cabecera `Content-Security-Policy` |
| `IndicadoresD2D3Test` | 9 | Activas | D2/D3: cálculo determinista de % en rango 7d, tiempo medio de atención/cierre, disponibilidad de nodos, tendencias (`SUBE`/`BAJA`/`ESTABLE`/`SIN_REFERENCIA`), eliminación de N+1 y doble consulta, y permisos/auditoría de `ReporteController` (unitaria, sin BD) |
| `ReporteCultivoExcelExporterTest` | 2 | Activas | D2/D3: generación y lectura con Apache POI de las 3 hojas (`Resumen e Indicadores`, `Lecturas`, `Alertas`) con datos y cultivo vacío (unitaria, sin BD) |
| `HistoricoEscalableD1UnitTest` | 10 | Activas | D1: paginación de 50 filas con conservación de filtros, agregación diaria SQL (`date_trunc`) para rangos > 14 días, consulta paginada de alertas y `ValidadorCoordenadasPiura` (unitaria, sin BD) |
| `MotorAgronomicoB2A3UnitTest` | 24 | Activas | B2/A3/B3: plantillas de umbrales (5 cultivos MIDAGRI/FAO), 8 combinaciones de recomendaciones + aviso de lluvia con pronóstico, atención con responsable/comentario/auditoría, guardia defensiva `RangoFisico`, nodos compartidos N:M y lecturas atrasadas sin reabrir episodios cerrados (unitaria, sin BD) |

### Bloque de pruebas adicionales por frentes paralelos de cierre (C2/C3 y D2/D3)

Al consolidar las ramas de Sprint 2 y Sprint 3 en `main` para la versión **1.0.0**, la suite
se amplía con los siguientes conjuntos de pruebas específicas:

- **Frente C · Seguridad y cuenta (`C2` / `C3`):** pruebas de **Mi perfil** (`/perfil`:
  edición de nombre, cambio de contraseña exigiendo clave actual y política de C1,
  desactivación de cuenta bloqueada si es el último administrador de algún cultivo), vista de
  **Actividad / Auditoría** por cultivo (acceso exclusivo de administrador, 403 para
  colaborador y usuario ajeno), presencia y compatibilidad de la cabecera
  `Content-Security-Policy` (CSP) y cierre de hallazgos de seguridad.
- **Frente D · Indicadores, reportes y rendimiento (`D2` / `D3`):** pruebas unitarias y de
  integración de los indicadores de gestión en `DashboardService` (% de lecturas dentro de
  rango en 7 días, tiempo medio de atención de alertas y disponibilidad de nodos), cálculo de
  **tendencia por variable** en el histórico (sube / baja / se mantiene), generación y
  permisos del **reporte Excel multi-hoja por cultivo** (403 para usuario ajeno) y pruebas de
  rendimiento/verificación de KPIs sobre 30 días de lecturas.

### Escribir pruebas nuevas

- Un servicio nuevo → `XxxServiceTest` con `@SpringBootTest` y `@Transactional`.
- Una regla de permisos nueva → caso en `AutorizacionWebTest` con `.with(user("correo"))`
  (y `.with(csrf())` en los `POST`), usando usuarios creados en la propia prueba.
- Un bug corregido → primero una prueba que falle reproduciéndolo, después la corrección.
- Nombres en español que describan el comportamiento: `noPermiteQuitarAlUnicoAdministrador`.

---

## Plan formal de pruebas de aceptación (E1 / E3)

Este plan valida de punta a punta los requerimientos funcionales (`RF-01` a `RF-08`) y las
capacidades de cierre (`A1`–`A3`, `B1`, `C1`–`C3`, `D2`–`D3`, `E1`–`E3`) antes de liberar la
versión **1.0.0**.

> **Convención de estado:** `Aprobado` (verificado en entorno integrado), `Pendiente` (por
> ejecutar tras el merge final en `main`), `Fallido` (requiere issue de corrección antes de
> etiquetar `v1.0.0`).

| ID | Requerimiento / Frente | Precondiciones | Pasos concretos | Resultado esperado | Estado |
|---|---|---|---|---|:---:|
| **CA-01** | **RF-01 · Registro y autenticación** | App levantada sobre BD con esquema válido | 1. Abrir `/registro` y enviar formulario con datos inválidos y contraseña débil (`12345`).<br>2. Corregir con contraseña válida (mín. 8 caracteres, letras y números) y registrar.<br>3. Iniciar sesión en `/login` y luego cerrar sesión con `POST /logout`. | 1. Errores visibles por campo; no se crea cuenta.<br>2. Redirige a `/login?registrado` y permite ingresar a `/dashboard`.<br>3. La sesión se invalida, se borra `JSESSIONID` y vuelve a `/?logout`. | Pendiente |
| **CA-02** | **RF-02 · CRUD de cultivos y nodos** | Sesión iniciada como `admin@agropiura.com` | 1. Crear cultivo en `/cultivos/nuevo` con nombre, tipo, ubicación y coordenadas dentro de Piura.<br>2. Editar el cultivo y guardar.<br>3. En el detalle, registrar un nodo nuevo.<br>4. Al finalizar la prueba, eliminar el cultivo tras confirmar. | 1. Cultivo visible en `/cultivos`, `/dashboard` y `/mapa`; creador queda como administrador.<br>2. Cambios persistidos.<br>3. Nodo listado con sus 4 sensores.<br>4. Cultivo y nodos exclusivos eliminados (conservando nodos compartidos). | Pendiente |
| **CA-03** | **RF-03 + B1 · Umbrales y rangos físicos** | Cultivo propio creado; sesión como administrador | 1. Abrir `/cultivos/{id}/umbrales` e intentar guardar `mínimo > máximo` (ej. 60 y 30).<br>2. Intentar guardar `pH = 20` o `humedad = 150`.<br>3. Guardar umbral válido (ej. humedad suelo 30–70 %) y volver a guardar sobre la misma variable (35–65 %). | 1. Error en el formulario; no persiste.<br>2. Rechazado por `RangoFisico` con mensaje claro.<br>3. Se guarda y la segunda vez se actualiza sin duplicar fila. | Pendiente |
| **CA-04** | **RF-04 · Dashboard de monitoreo** | Usuario con al menos un cultivo con lecturas recientes | 1. Ingresar a `/dashboard` con `admin@agropiura.com`.<br>2. Ingresar en otra ventana con `usuario@agropiura.com` (sin cultivos). | 1. Muestra resumen de cultivos propios, última lectura por variable, estado visual y contador de alertas abiertas.<br>2. Muestra estado vacío orientando a registrar el primer cultivo. | Pendiente |
| **CA-05** | **RF-05 + B1 · Alertas por episodio y severidad** | Cultivo con umbral de humedad de suelo 30–70 % y nodo activo | 1. Enviar 5 lecturas consecutivas bajo 30 % (ej. 28 %, 26 %, 22 %, 18 %, 15 %).<br>2. Revisar `/alertas` y el contador del menú lateral.<br>3. Enviar una lectura dentro de rango (45 %).<br>4. Atender la alerta y marcar la notificación como leída. | 1. Se crea **un solo episodio** abierto y una sola notificación por usuario; `cantidad_lecturas = 5` y `severidad` escala hasta `critica`.<br>2. Contador refleja episodios abiertos (no número de lecturas) con etiqueta textual + visual.<br>3. El episodio pasa a `cerrada` con `fecha_cierre`.<br>4. Queda atendida y la notificación marcada como leída. | Pendiente |
| **CA-06** | **RF-06 · Clima de terceros y degradación** | Cultivo con ubicación válida (ej. `Tambogrande, Piura`) | 1. Arrancar la app **sin** `OPENWEATHER_API_KEY` y abrir `/dashboard`.<br>2. Arrancar **con** `OPENWEATHER_API_KEY` válida y recargar `/dashboard` dos veces seguidas. | 1. El panel de clima se oculta limpiamente sin errores en pantalla ni excepciones.<br>2. Muestra temperatura, humedad y descripción; la segunda carga responde desde caché Guava. | Pendiente |
| **CA-07** | **RF-07 · Roles por cultivo y aislamiento** | `admin@agropiura.com`, `colaborador@agropiura.com` y `usuario@agropiura.com` | 1. Como admin, asignar a `colaborador@agropiura.com` en un cultivo e intentar quitarse a sí mismo siendo único admin.<br>2. Entrar como colaborador: abrir detalle, simular lectura e intentar `POST` a editar/umbrales/nodos.<br>3. Entrar como `usuario@agropiura.com` y navegar a `/cultivos/{id}` ajeno e inexistente. | 1. Asignación exitosa; el sistema impide quitar o degradar al último administrador.<br>2. Colaborador visualiza y simula, no ve botones de administración y recibe **403** si fuerza rutas de admin.<br>3. Cultivo ajeno e inexistente devuelven **403** sin revelar existencia. | Pendiente |
| **CA-08** | **RF-08 · Histórico, filtros y Excel** | Cultivo con lecturas de varios días | 1. Abrir `/cultivos/{id}/historico`.<br>2. Filtrar con solo `desde`, solo `hasta` y con rango invertido (`desde > hasta`).<br>3. Descargar `/cultivos/{id}/historico/exportar.xlsx` con filtro activo y abrir el archivo. | 1. Renderiza gráfica Chart.js (local), resumen mín/máx/promedio y tabla.<br>2. Filtros parciales funcionan; rango invertido muestra aviso sin error 500.<br>3. Archivo `.xlsx` válido que respeta el filtro aplicado. | Pendiente |
| **CA-09** | **A1 · Token de nodo y validación física** | Cultivo propio; sesión como administrador | 1. Pulsar **Registrar nodo nuevo** y copiar el token mostrado.<br>2. Recargar `/cultivos/{id}` y consultar `dispositivo_iot.token_hash` y `logs/agropiura.log`.<br>3. Enviar lectura con `ph_suelo = 20` y `temperatura_ambiente = -50`. | 1. Token de 43 caracteres se muestra **una sola vez**.<br>2. Al recargar no reaparece; en BD solo hay hash BCrypt y nunca aparece en logs.<br>3. Respuesta HTTP 200 con `rechazos`, no se guarda en `lecturas`, no crea alerta y deja `WARN` en log. | Pendiente |
| **CA-10** | **A2 · API `/api/telemetria` y estado de nodos** | Nodo activo con token válido; `iot/simulador_nodo.py` disponible | 1. Enviar `POST /api/telemetria` sin token y con token inválido.<br>2. Enviar lote válido con `Authorization: Bearer <token>` usando `simulador_nodo.py`.<br>3. Desactivar el nodo desde la web y reintentar envío.<br>4. Regenerar token y probar el token anterior. | 1. Responde **401** en JSON (sin redirigir a `/login`).<br>2. Responde **200**, guarda lecturas, actualiza `ultima_conexion` y marca el nodo como **En línea**.<br>3. Responde **403** en JSON.<br>4. Token anterior devuelve **401**; el nuevo funciona. | Pendiente |
| **CA-11** | **A3 · Idempotencia y lecturas repetidas** | Nodo activo con token válido | 1. Enviar dos veces el mismo payload JSON incluyendo `fechaHora` fija.<br>2. Verificar conteo de filas en `lecturas` y campo `lecturasDuplicadas` en la respuesta. | 1. Primer envío: `lecturasProcesadas = N`, `lecturasDuplicadas = 0`.<br>2. Segundo envío: HTTP 200, `lecturasProcesadas = 0`, `lecturasDuplicadas = N`, sin duplicar lecturas ni alertas (respaldado por `uq_lecturas_sensor_fecha`). | Pendiente |
| **CA-12** | **C1 · Estado de cuenta, bloqueo y auditoría** | Usuario de prueba activo y otro marcado `inactivo` en BD | 1. Intentar ingresar con el usuario `inactivo`.<br>2. Fallar la contraseña 5 veces seguidas con el usuario activo.<br>3. Intentar ingresar con la contraseña correcta durante el bloqueo.<br>4. Revisar tabla `auditoria`. | 1. Redirige a `/login?error` con mensaje genérico (no revela estado).<br>2. Al 5.º fallo la cuenta queda bloqueada por 15 min.<br>3. Incluso con clave correcta no entra hasta vencer `bloqueado_hasta`.<br>4. Quedan registrados `LOGIN_FALLIDO`, `CUENTA_BLOQUEADA` y `LOGIN_EXITOSO`. | Pendiente |
| **CA-13** | **C2 · Perfil, actividad y cabecera CSP** | Rama C2 integrada; sesión iniciada | 1. Abrir `/perfil`, editar nombre y cambiar contraseña (primero con actual incorrecta, luego correcta).<br>2. Intentar desactivar cuenta siendo último admin de un cultivo.<br>3. Abrir vista **Actividad** de un cultivo como admin y como colaborador/ajeno.<br>4. Inspeccionar cabecera `Content-Security-Policy` y consola del navegador en todas las vistas. | 1. Rechaza clave actual incorrecta y aplica política C1; persiste cambio válido.<br>2. Bloquea desactivación listando los cultivos afectados.<br>3. Admin ve eventos de auditoría; colaborador y ajeno reciben **403**.<br>4. Cabecera CSP presente; mapa, gráficas y fuentes cargan sin violaciones en consola. | Pendiente |
| **CA-14** | **C3 · Cierre de seguridad y CSRF** | Suite completa y revisión C3 integrada | 1. Enviar `POST` a una ruta web protegida sin token CSRF.<br>2. Verificar `git ls-files` para confirmar que `application.properties` y secretos no están versionados.<br>3. Provocar un 404 y un error 400 y revisar respuesta HTML. | 1. Rechazado con **403**.<br>2. Ningún archivo `.properties` con credenciales ni tokens en el repo.<br>3. Páginas de error limpias sin stacktraces ni mensajes internos (`include-stacktrace=never`). | Pendiente |
| **CA-15** | **D2 · KPIs, tendencia y reporte Excel multi-hoja** | Rama D2 integrada; cultivo con 7+ días de lecturas, alertas atendidas y nodos | 1. Abrir `/dashboard` y verificar los 3 KPIs de gestión (% en rango 7 d, tiempo medio de atención, disponibilidad de nodos).<br>2. Abrir `/cultivos/{id}/historico` y comprobar indicador de tendencia por variable.<br>3. Descargar reporte Excel multi-hoja del cultivo y probar la URL con un usuario ajeno.<br>4. Confirmar que no existen pantallas o botones sin lógica (pagos/planes falsos). | 1. KPIs visibles y coherentes con el sistema visual.<br>2. Tendencia mostrada con icono y texto (sube / baja / se mantiene).<br>3. Libro `.xlsx` con hojas de resumen/KPIs, lecturas y alertas/atención; usuario ajeno recibe **403**.<br>4. Cero elementos de relleno sin funcionalidad. | Pendiente |
| **CA-16** | **D3 · Verificación de KPIs y rendimiento** | BD cargada con `database/datos-demo.sql` (30 días de datos) | 1. Contrastar manualmente 2 casos por cada KPI contra consulta SQL directa.<br>2. Medir tiempo de respuesta de `/dashboard` y `/cultivos/{id}/historico` (rango de 30 días). | 1. Los valores mostrados coinciden con el cálculo manual.<br>2. Ambas vistas responden en **menos de 1 segundo**. | Pendiente |
| **CA-17** | **E1 · CI, perfil `prod` y datos demo** | Pull request de prueba; PostgreSQL limpio | 1. Verificar workflow `.github/workflows/ci.yml` en GitHub Actions.<br>2. Ejecutar `database/datos-demo.sql` sobre una BD nueva con `esquema.sql`.<br>3. Arrancar con `--spring.profiles.active=prod` y comprobar si existe `admin@agropiura.com`. | 1. Pipeline ejecuta JDK 25 + PostgreSQL + `mvnw test` en verde.<br>2. `datos-demo.sql` carga sin errores cultivos de Piura y 30 días de lecturas.<br>3. En perfil `prod` no se siembra el administrador demo. | Pendiente |
| **CA-18** | **E2 · Docker Compose y accesibilidad** | Docker instalado en equipo sin Java/PostgreSQL locales | 1. Ejecutar `docker compose up --build` en un directorio limpio.<br>2. Recorrer vistas principales en 1440px y 390px usando solo teclado (`Tab`, `Enter`, `Escape`). | 1. Contenedores `app` y `postgres` inician saludables y sirven `http://localhost:8080/login`.<br>2. Sin scroll horizontal, foco visible, "Saltar al contenido" al primer `Tab` y menú móvil cierra con `Escape`. | Pendiente |
| **CA-19** | **E3 · Versión `1.0.0`, instalación limpia y demo** | `pom.xml` en `1.0.0`, `docs/README.md` y `docs/14-guion-presentacion.md` | 1. Compilar paquete final (`./mvnw -DskipTests package`) y verificar artefacto `AgroPiuraIoT-1.0.0.jar`.<br>2. Ensayar el guion completo de `docs/14-guion-presentacion.md` incluyendo Plan B sin red y sin ESP32 físico. | 1. Build limpio con artefacto `1.0.0` y documentación coherente.<br>2. Demostración completa en 15–20 min sin bloqueos, con respaldo operativo. | Pendiente |

---

## Checklist de instalación limpia desde cero

### Opción A · Instalación manual con PostgreSQL local

- [ ] Equipo con **JDK 25** (`java -version`) y **PostgreSQL 15+** (`psql --version`).
- [ ] Clonar el repositorio en una carpeta limpia y copiar la configuración de ejemplo:
  ```bash
  cp src/main/resources/application.properties.example src/main/resources/application.properties
  ```
- [ ] Crear una base de datos vacía y aplicar únicamente `database/esquema.sql`:
  ```bash
  createdb -h localhost -U postgres agropiura_limpia
  psql -h localhost -U postgres -d agropiura_limpia -f database/esquema.sql
  ```
- [ ] Definir `DB_URL` (si cambia el nombre de la BD) y `DB_PASSWORD` por variable de entorno.
- [ ] Arrancar con `./mvnw spring-boot:run` (o `java -jar target/AgroPiuraIoT-1.0.0.jar`):
  - [ ] Hibernate valida el esquema (`ddl-auto=validate`) sin errores.
  - [ ] El log confirma catálogos sembrados (`roles`, `tipo_sensor`) y usuarios demo (en perfil local).
  - [ ] `http://localhost:8080/login` responde HTTP 200.
- [ ] *(Opcional para demostración)* Cargar `database/datos-demo.sql` y confirmar cultivos reales de Piura, nodos y 30 días de histórico visibles al ingresar.
- [ ] Ejecutar `./mvnw test`: suite en verde y sin dejar datos residuales en la BD.

### Opción B · Instalación limpia con Docker Compose (E2)

- [ ] Equipo con **Docker** y **Docker Compose** (sin necesidad de instalar JDK 25 ni PostgreSQL).
- [ ] Definir variables de entorno requeridas (`.env` local no versionado o variables de sesión, ver [01-instalacion-y-ejecucion.md](01-instalacion-y-ejecucion.md)).
- [ ] Ejecutar:
  ```bash
  docker compose down -v
  docker compose up --build
  ```
- [ ] Verificar que PostgreSQL inicializa `database/esquema.sql`, la aplicación espera a que la BD esté lista y responde en `http://localhost:8080/login`.
- [ ] Verificar login con `admin@agropiura.com` y envío de una lectura de prueba con `iot/simulador_nodo.py` contra `http://localhost:8080/api/telemetria`.

---

## Verificación manual rápida previa a la entrega

Con la aplicación corriendo sobre la BD limpia o de demostración:

**Usuario nuevo y seguridad de cuenta**
- [ ] Registro con datos inválidos o contraseña sin letras/números muestra errores por campo y no crea cuenta.
- [ ] Registro válido → login → dashboard vacío con mensaje de qué hacer.
- [ ] Login con clave incorrecta muestra aviso genérico; 5 fallos consecutivos bloquean la cuenta 15 minutos.
- [ ] Mi perfil (`/perfil`) permite actualizar nombre y contraseña; impide desactivar si es único administrador de un cultivo.

**Cultivo completo, telemetría y alertas**
- [ ] Crear cultivo con coordenadas en Piura → aparece en cultivos, dashboard y mapa.
- [ ] Registrar nodo → el token se muestra una sola vez y el detalle lista los 4 sensores.
- [ ] Umbral con mínimo > máximo o fuera de rango físico muestra error; umbral válido se guarda.
- [ ] Enviar lecturas con `iot/simulador_nodo.py --anomalia` (o **Simular lectura**) → se agrupa en un solo episodio con severidad y sube el contador del menú.
- [ ] Atender alerta y marcar notificación como leída.
- [ ] Asignar acceso a otro usuario (y a un correo inexistente: error claro).
- [ ] Histórico con gráfica, tendencia y filtros (solo "desde", solo "hasta" y rango invertido).
- [ ] Exportar cultivos, histórico y reporte multi-hoja a Excel y abrir los archivos.
- [ ] Eliminar un cultivo de prueba (pide confirmación).

**Seguridad y permisos**
- [ ] Con `usuario@agropiura.com`: el cultivo ajeno no aparece y su URL devuelve **403**.
- [ ] Con `colaborador@agropiura.com`: ve el cultivo y simula lecturas, pero no tiene botones de editar, eliminar, umbrales, nodos ni actividad (y recibe **403** si los fuerza).
- [ ] Sin sesión, cualquier página interna redirige a `/login`; `/api/telemetria` sin token responde **401** en JSON.
- [ ] Una ruta inexistente muestra la página **404** sin trazas.

**Interfaz y accesibilidad**
- [ ] Todas las páginas a **1440px** y **390px** de ancho sin desplazamiento horizontal.
- [ ] Menú móvil abre y cierra (también con `Escape`).
- [ ] Navegación con teclado: primer `Tab` enfoca "Saltar al contenido", foco siempre visible.
- [ ] Consola del navegador sin errores de JavaScript ni bloqueos CSP.

---

## Registro de verificaciones

### Verificación de compilación y cierre E3 (versión `1.0.0`)

- `pom.xml` actualizado a versión **`1.0.0`** con metadatos completos y verificado con
  `./mvnw test-compile -o -q -Daether.syncContext.named.factory=noop` (compilación en verde
  con JDK 25).
- Inventario de pruebas auditado directamente sobre `src/test/java/com/utp/AgroPiuraIoT/`:
  **24 clases, 175 pruebas** (170 activas, 5 `@Disabled` documentadas en
  `ValidacionAgronomicaTest`), más el bloque de pruebas de los frentes paralelos `C2/C3` y
  `D2/D3` al consolidar en `main`.
- Plan formal de aceptación (`CA-01` a `CA-19`) listo para registrar la corrida final
  post-integración sobre `main`.

### Última verificación completa en navegador + PostgreSQL local (17/11/2026)

- `mvnw clean test`: suite previa ejecutada en verde con JDK 25.
- Instalación limpia en BD temporal con `database/esquema.sql`: arranca, valida esquema y
  siembra catálogos y cuentas demo.
- Recorrido completo en navegador con usuario de prueba (registro, cultivo, nodo, umbrales,
  simulación, alertas, accesos, histórico, exportaciones, aislamiento, CSRF, eliminación y
  cierre de sesión): correcto.
- Administrador demo: 12 páginas internas y 3 públicas respondieron 200 a 1440px y 390px sin
  desplazamiento horizontal ni errores de JavaScript.
