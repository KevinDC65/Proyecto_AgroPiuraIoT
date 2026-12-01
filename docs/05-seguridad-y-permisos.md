# 05 · Seguridad y permisos

## Autenticación

- Login por formulario con Spring Security (`config/SecurityConfig`). El correo es el
  nombre de usuario.
- Contraseñas guardadas con **BCrypt**; nunca en texto plano ni en logs.
- **Política de contraseñas (C1):** en el registro (`RegistroRequest` y `UsuarioService`) se
  exigen entre 8 y 72 caracteres combinando al menos una letra y un número. Las cuentas
  existentes previas siguen pudiendo iniciar sesión.
- **Estado de cuenta y bloqueo temporal (C1):** `AppUserDetailsService` marca como
  deshabilitadas las cuentas con `estado != 'activo'` y como bloqueadas las que tienen
  `bloqueado_hasta` vigente. `EventosAutenticacionListener` escucha los eventos de
  autenticación de Spring Security: 5 intentos fallidos bloquean la cuenta por 15 minutos
  (configurables vía `agro.seguridad.max-intentos-fallidos` y `agro.seguridad.bloqueo-minutos`);
  un ingreso correcto reinicia el contador.
- **No enumeración de usuarios:** todos los fallos de login (correo inexistente, clave
  incorrecta, cuenta inactiva o bloqueada) redirigen a `/login?error` con el mismo mensaje
  genérico.
- **Auditoría (C1/C2):** se registran en la tabla `auditoria` vía `AuditoriaService`:
  - Autenticación (C1): `LOGIN_EXITOSO`, `LOGIN_FALLIDO`, `CUENTA_BLOQUEADA`.
  - Perfil y cuenta (C2): `PERFIL_ACTUALIZADO`, `CONTRASENA_ACTUALIZADA`, `CUENTA_DESACTIVADA`.
  - Cultivos, accesos, umbrales y reportes (C2): `CULTIVO_CREADO`, `CULTIVO_ACTUALIZADO`,
    `CULTIVO_ELIMINADO`, `NODO_ASIGNADO`, `ACCESO_ASIGNADO`, `ACCESO_REVOCADO`,
    `UMBRAL_ACTUALIZADO`, `UMBRAL_ELIMINADO`, `REPORTE_EXPORTADO`.
  - Nodos IoT (A2): `NODO_REGISTRADO`, `NODO_ACTIVADO`, `NODO_DESACTIVADO`,
    `NODO_TOKEN_REGENERADO`.
  - Ningún registro de auditoría ni log incluye contraseñas, hashes ni tokens en texto plano.
- **Mi perfil y desactivación segura (C2):**
  - Ruta `/perfil` (`PerfilController`) accesible solo con sesión activa: permite ver y
    actualizar el nombre (`POST /perfil/nombre`), cambiar la contraseña (`POST /perfil/contrasena`)
    verificando previamente la clave actual con `PasswordEncoder.matches` y aplicando la misma
    política C1 (8–72 caracteres con al menos una letra y un número), y desactivar la propia
    cuenta (`POST /perfil/desactivar`).
  - **Regla de desactivación segura:** `UsuarioService.desactivarCuenta` comprueba en
    `UsuarioCultivoRepository` si el usuario es el **único administrador** de algún cultivo.
    Si lo es, rechaza la operación con `ReglaNegocioException` indicando explícitamente los
    nombres de los cultivos bloqueantes para evitar parcelas huérfanas. Si puede desactivarse,
    cambia `estado = 'inactivo'`, audita `CUENTA_DESACTIVADA`, invalida la sesión HTTP y borra
    `JSESSIONID` redirigiendo a `/login?desactivada`. Al estar inactiva, `AppUserDetailsService`
    impide volver a iniciar sesión.
- Rutas públicas: `/`, `/login`, `/registro`, `/css/**`, `/js/**`, `/img/**`, `/error`.
  Todo lo demás exige sesión y redirige a `/login`.
- `/api/**` (A2/C3) usa una cadena de seguridad separada (`@Order(1)`, `SessionCreationPolicy.STATELESS`,
  sin CSRF y sin redirección al login). Solo `POST /api/telemetria` está abierto y exige
  cabecera `Authorization: Bearer <token>` de un nodo activo (`ROLE_NODO`).
  - **Validación O(1) de tokens Bearer (C3):** `NodoTokenService` emite tokens estructurados
    `ap_<idNodo>_<secreto>` (prefijo con el ID del nodo + 256 bits de azar en Base64 URL sin
    relleno, 43 caracteres; total ≤ 72 bytes para BCrypt). Se guarda solo el hash BCrypt en
    `dispositivo_iot.token_hash` y el valor plano se muestra una sola vez al crearlo o
    regenerarlo. `TokenNodoService` extrae `idNodo` del prefijo para consultar una única fila
    por clave primaria y ejecutar a lo sumo una comprobación BCrypt (**O(1)**), eliminando el
    escaneo lineal O(N) vulnerable a DoS. Tokens con formato inválido se rechazan de inmediato
    sin consultar la BD ni ejecutar BCrypt. Sin token o con token inválido responde `401` en JSON;
    si el nodo está inactivo responde `403` en JSON. Ver [12-api-de-lecturas.md](12-api-de-lecturas.md).
- Login correcto → `/dashboard`. Login fallido → `/login?error`. Cerrar sesión (POST
  `/logout`) borra la cookie `JSESSIONID` y vuelve a `/?logout` con un aviso.
- **CSRF activo** en todos los formularios POST. Con `th:action` Thymeleaf añade el token
  solo; un formulario escrito con `action` plano o una petición sin token responde 403.

## Roles por cultivo (RF-07)

El rol **no es global**: se guarda por cultivo en `usuario_cultivo`. Una misma persona
puede ser administradora de un cultivo y colaboradora en otro.

| Acción | Colaborador | Administrador del cultivo |
|---|:---:|:---:|
| Ver detalle, umbrales, histórico y accesos | ✔ | ✔ |
| Exportar el histórico a Excel | ✔ | ✔ |
| Simular lecturas y atender alertas | ✔ | ✔ |
| Editar o eliminar el cultivo | | ✔ |
| Registrar o asignar nodos (solo nodos libres o de cultivos que administra) | | ✔ |
| Crear, editar o eliminar umbrales | | ✔ |
| Asignar, cambiar o quitar accesos | | ✔ |
| Ver registro de Actividad (auditoría del cultivo) | | ✔ |

- Quien crea un cultivo queda como su administrador.
- No se puede quitar ni degradar al **último** administrador de un cultivo, ni desactivar una
  cuenta mientras sea el único administrador de alguna parcela.
- **Protección contra IDOR/BOLA en asignación de nodos (C3):** `POST /cultivos/{id}/dispositivos`
  verifica en `CultivoService.asignarDispositivo(idCultivo, idDispositivo, correoActor)` que el
  nodo no pertenezca a ningún cultivo ajeno: solo permite vincular un nodo si todavía no está
  asignado a ningún cultivo o si el usuario es administrador de **todos** los cultivos a los que
  ese nodo pertenece. Si no cumple (o si el ID no existe), responde con el mismo mensaje de error
  para no permitir enumeración de IDs de dispositivos.
- **Vista Actividad por cultivo (C2):** `GET /cultivos/{id}/actividad` (`ActividadController`)
  está protegida con `@PreAuthorize("@permisos.puedeAdministrar(#id, authentication)")` y muestra
  los eventos de auditoría del cultivo y de sus dispositivos; colaboradores y usuarios ajenos
  reciben `403`.
- Cada persona solo ve sus cultivos, alertas, mapa y exportaciones.
- La vista oculta los botones que la persona no puede usar, pero **la protección real está
  en el servidor**: aunque alguien envíe el formulario a mano, recibe 403.

### Cómo se aplica

`security/PermisosCultivo` es un bean llamado `permisos` con tres comprobaciones:

```java
@PreAuthorize("@permisos.puedeVer(#idCultivo, authentication)")          // miembro
@PreAuthorize("@permisos.puedeAdministrar(#idCultivo, authentication)")  // administrador
@PreAuthorize("@permisos.puedeVerAlerta(#idAlerta, authentication)")     // miembro del cultivo de la alerta
```

Cada método de controlador que recibe un id de cultivo **debe** llevar una de estas
anotaciones. Un cultivo inexistente se trata igual que uno ajeno (403), para no revelar
qué ids existen. Las listas generales (`/cultivos`, `/dashboard`, `/alertas`, `/mapa`) se
filtran en el servicio con el correo de la sesión (`listarPara(correo)`).

## Manejo de errores

| Situación | Respuesta | Vista |
|---|---|---|
| Dato inválido en un formulario (Bean Validation) | Se vuelve a mostrar el formulario con el error bajo cada campo | La misma |
| Regla de negocio incumplida (`ReglaNegocioException`) | Mensaje en el formulario; si se escapa, **400** | La misma / `error/4xx.html` |
| Recurso inexistente (`RecursoNoEncontradoException`) | **404** | `error/404.html` |
| Sin permiso sobre el cultivo / sin token CSRF | **403** | `error/403.html` |
| Error inesperado | **500** sin trazas ni mensajes internos | `error/5xx.html` |

`server.error.include-stacktrace=never` y `server.error.include-message=never` impiden que
se filtren detalles internos.

## Secretos y configuración

- `application.properties` nunca se sube (regla `*.properties` en `.gitignore`). Solo se
  versiona `application.properties.example`, sin claves reales.
- Claves por variables de entorno: `DB_PASSWORD`, `OPENWEATHER_API_KEY`, `ADMIN_DEMO_CLAVE`.
- El administrador de demostración usa una clave pública (`AgroAdmin2026`). Fuera del
  entorno local: definir `ADMIN_DEMO_CLAVE` o desactivarlo con
  `agro.demo.admin.habilitado=false`. Al arrancar con la clave por defecto, el log muestra
  una advertencia.
- Si una clave llega a subirse por error al repositorio, hay que **cambiarla** (no basta con
  borrarla en un commit nuevo: queda en el historial).

## Cabeceras de seguridad HTTP (C2)

En la cadena web (`SecurityConfig.filtroSeguridad`) se configuran las cabeceras:

- **`Content-Security-Policy`:**
  - `default-src 'self'`
  - `script-src 'self' 'unsafe-inline' https://unpkg.com` (scripts locales, Chart.js local, Leaflet en unpkg e inicialización inline de gráficas/mapa)
  - `style-src 'self' 'unsafe-inline' https://fonts.googleapis.com https://unpkg.com`
  - `font-src 'self' https://fonts.gstatic.com`
  - `img-src 'self' data: https://*.tile.openstreetmap.org https://unpkg.com`
  - `connect-src 'self'`
  - `frame-ancestors 'none'`
  - `base-uri 'self'`
  - `form-action 'self'`
- **`Referrer-Policy`:** `strict-origin-when-cross-origin`.
- **`X-Frame-Options`:** `DENY` (refuerzo compatible con navegadores antiguos frente a clickjacking).
- **`X-Content-Type-Options`:** `nosniff` (por defecto en Spring Security).
