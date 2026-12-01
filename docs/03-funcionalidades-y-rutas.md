# 03 · Funcionalidades y rutas

## Requerimientos funcionales

| RF | Descripción | Estado | Dónde |
|---|---|:---:|---|
| RF-01 | Registro e inicio de sesión con contraseña cifrada (BCrypt), bloqueo por intentos fallidos y auditoría (C1) | ✔ | `AuthController`, `UsuarioService`, `AppUserDetailsService`, `EventosAutenticacionListener`, `AuditoriaService` |
| RF-02 | CRUD de cultivos y gestión de nodos IoT (estado en línea, activación/desactivación y tokens Bearer, A1–A3) | ✔ | `CultivoController`, `CultivoService`, `NodoService`, `TelemetriaController`, `TelemetriaService` |
| RF-03 | Umbrales mínimo/máximo por cultivo y variable con validación física (`RangoFisico`, B1) | ✔ | `UmbralController`, `UmbralService` |
| RF-04 | Dashboard con resumen de cultivos e indicadores de gestión: % en rango 7d, tiempo medio de cierre y disponibilidad de nodos (D2/D3) | ✔ | `DashboardController`, `DashboardService` |
| RF-05 | Motor de alertas por episodios, severidad y alertas de nodo sin conexión (B1, A2) | ✔ | `AlertaController`, `AlertasService`, `NodoService` |
| RF-06 | Clima de terceros (OpenWeatherMap) | ✔ | `ClimaService`, `OpenWeatherCliente` |
| RF-07 | Roles administrador / colaborador por cultivo | ✔ | `AccesoController`, `AccesoService`, `PermisosCultivo` |
| RF-08 | Histórico por cultivo con gráfica, tendencia semanal y exportación a Excel + reporte integral de 3 hojas (D2/D3) | ✔ | `HistoricoController`, `HistoricoService`, `ReporteController`, `ReporteService` |
| — | Mapa de cultivos | ✔ | `MapaController` |
| — | Simulador de lecturas (demostración) | ✔ | `SimuladorService` |

Elementos resueltos o retirados respecto a la versión inicial:
- Bloqueo por intentos fallidos, política de contraseñas, perfil propio, auditoría en uso, cabecera CSP, fix IDOR de nodos y tokens O(1) implementados (C1, C2, C3).
- Recepción real de lecturas desde nodos ESP32 habilitada en `POST /api/telemetria` con token Bearer y prevención de duplicados (A1, A2, A3).
- Alertas agrupadas por episodios con severidad, cierre automático, recomendaciones agronómicas (con aviso opcional de lluvia), plantillas por tipo de cultivo (MIDAGRI/FAO) y atención con responsable/fecha/comentario implementadas (B1, B2, B3).
- Histórico y alertas paginados a 50 filas por página, agregación diaria en BD (`date_trunc('day', fecha_hora)`) para rangos > 14 días y validación geográfica en Piura implementados (D1).
- Elementos sin lógica de negocio ("Pagos" y "Plan Productor") retirados del menú lateral (D2).

Todos los frentes del plan de sprints (A1–E3, 15/15 issues) están integrados en `main` para la versión **1.0.0**.

## Pantallas

| Pantalla | Qué muestra | Acciones |
|---|---|---|
| **Portada** `/` | Presentación del producto con una vista de ejemplo de la app (datos ilustrativos) | Ingresar, crear cuenta |
| **Login** `/login` | Formulario de acceso; avisos de error, bloqueo temporal, cuenta desactivada y sesión cerrada | — |
| **Registro** `/registro` | Nombre, correo, contraseña (mín. 8 caracteres, letras y números) y confirmación | — |
| **Dashboard** `/dashboard` | Indicadores operativos (cultivos activos, alertas abiertas, humedad y temperatura promedio), indicadores de gestión (% de lecturas en rango 7d, tiempo medio de cierre de alertas, disponibilidad de nodos), estado por cultivo y panel de clima | Ir al detalle de cada cultivo, abrir mapa |
| **Cultivos** `/cultivos` | Tabla de cultivos del usuario (tarjetas en celular) | Nuevo, exportar a Excel, ver detalle |
| **Detalle de cultivo** `/cultivos/{id}` | Datos del cultivo, nodos asignados con estado de conexión (`En línea`/`Sin conexión`/`Inactivo`), accesos rápidos | Simular lectura, registrar/asignar/activar/desactivar nodo, regenerar token, editar, eliminar, umbrales, histórico, accesos, actividad (admin) |
| **Actividad** `/cultivos/{id}/actividad` | Historial de auditoría del cultivo y sus nodos (solo administrador) | Consultar trazabilidad de cambios |
| **Mi perfil** `/perfil` | Datos de la cuenta autenticada | Editar nombre, cambiar contraseña, desactivar cuenta |
| **Umbrales** `/cultivos/{id}/umbrales` | Umbral de cada variable con su banda de rango | Guardar o eliminar umbral |
| **Alertas** `/alertas` | Notificaciones no leídas, episodios de alerta (severidad y estado) y alertas de nodo sin conexión | Marcar leída, marcar atendida, atender alerta de nodo |
| **Accesos** `/cultivos/{id}/accesos` | Personas con acceso y su rol | Asignar por correo, cambiar rol, quitar |
| **Histórico** `/cultivos/{id}/historico` | Gráfica cronológica, resumen por variable (mín, máx, promedio y tendencia semanal con símbolo + texto) y tabla de lecturas | Filtrar por fechas, exportar Excel histórico, descargar reporte integral (.xlsx de 3 hojas) |
| **Mapa** `/mapa` | Cultivos con coordenadas, marcados por estado | Ir al detalle |
| **Errores** | 403, 404, 4xx y 5xx con mensaje claro y enlace de regreso | — |

## Tabla de rutas

Todas las rutas, salvo las públicas y la API de nodos, requieren sesión web. "Miembro" es cualquier persona con acceso al cultivo; "Admin" es el administrador **de ese cultivo**.

| Método | Ruta | Permiso | Descripción |
|---|---|---|---|
| GET | `/` | Público | Portada |
| GET | `/login` | Público | Formulario de login (POST lo procesa Spring Security) |
| GET / POST | `/registro` | Público | Crear cuenta |
| POST | `/logout` | Sesión | Cerrar sesión; vuelve a `/?logout` |
| POST | `/api/telemetria` | **Bearer (token de nodo)** | Recepción autenticada de lecturas desde nodos ESP32 (`Authorization: Bearer <token>`), validación física (`RangoFisico`), prevención de duplicados (409) y evaluación de alertas |
| GET | `/dashboard` | Sesión | Resumen e indicadores de gestión (KPIs) de los cultivos propios |
| GET | `/cultivos` | Sesión | Lista de cultivos propios |
| GET | `/cultivos/nuevo` | Sesión | Formulario de alta |
| POST | `/cultivos` | Sesión | Crear cultivo (el creador queda como Admin) |
| GET | `/cultivos/exportar.xlsx` | Sesión | Excel con los cultivos propios |
| GET | `/cultivos/{id}` | Miembro | Detalle del cultivo y estado de sus nodos |
| GET / POST | `/cultivos/{id}/editar` | Admin | Editar cultivo |
| POST | `/cultivos/{id}/eliminar` | Admin | Eliminar cultivo (pide confirmación) |
| POST | `/cultivos/{id}/dispositivos/nuevo` | Admin | Registrar nodo nuevo con token único (BCrypt) y sensores |
| POST | `/cultivos/{id}/dispositivos` | Admin | Asignar un nodo existente por id |
| POST | `/cultivos/{id}/dispositivos/{idDispositivo}/estado` | Admin | Activar o desactivar un nodo (`activar=true/false`, auditado) |
| POST | `/cultivos/{id}/dispositivos/{idDispositivo}/token` | Admin | Regenerar token Bearer del nodo invalidando el anterior (auditado) |
| POST | `/cultivos/{id}/simular` | Miembro | Generar una ronda de lecturas simuladas |
| GET | `/umbrales` | Sesión | Redirige a los umbrales del primer cultivo (o a `/cultivos` si no hay) |
| GET | `/cultivos/{id}/umbrales` | Miembro | Ver umbrales |
| POST | `/cultivos/{id}/umbrales` | Admin | Guardar umbral |
| POST | `/cultivos/{id}/umbrales/{idUmbral}/eliminar` | Admin | Eliminar umbral |
| GET | `/alertas` | Sesión | Episodios de alerta, alertas de nodos sin conexión y notificaciones propias |
| POST | `/alertas/{idNotificacion}/leida` | Dueño de la notificación | Marcar notificación como leída |
| POST | `/alertas/{idAlerta}/atender` | Miembro del cultivo | Marcar episodio de alerta como atendido |
| POST | `/alertas/nodos/{idAlertaNodo}/atender` | Miembro del cultivo | Marcar alerta de nodo sin conexión como atendida |
| GET | `/cultivos/{id}/accesos` | Miembro | Ver accesos del cultivo |
| POST | `/cultivos/{id}/accesos` | Admin | Asignar o cambiar rol |
| POST | `/cultivos/{id}/accesos/quitar` | Admin | Quitar acceso |
| GET | `/historico` | Sesión | Redirige al histórico del primer cultivo (o a `/cultivos` si no hay) |
| GET | `/cultivos/{id}/historico?desde=&hasta=` | Miembro | Histórico filtrado con gráfica, resumen y tendencia semanal |
| GET | `/cultivos/{id}/historico/exportar.xlsx?desde=&hasta=` | Miembro | Excel del histórico con el mismo filtro |
| GET | `/cultivos/{id}/reporte.xlsx?desde=&hasta=` | Miembro | Reporte integral Excel de 3 hojas (`Resumen e Indicadores`, `Lecturas`, `Alertas`), auditado (`REPORTE_EXPORTADO`) |
| GET | `/mapa` | Sesión | Mapa geoespacial de cultivos propios |
| GET | `/perfil` | Sesión | Gestión de cuenta propia (C2) |
| POST | `/perfil/nombre` | Sesión | Actualizar nombre del usuario (auditado, C2) |
| POST | `/perfil/contrasena` | Sesión | Cambiar contraseña validando clave actual y política C1 (auditado, C2) |
| POST | `/perfil/desactivar` | Sesión | Desactivar cuenta propia si no es último admin de ningún cultivo (auditado, C2) |
| GET | `/cultivos/{id}/actividad` | Admin | Historial de auditoría y actividad registrada sobre el cultivo y sus nodos (C2) |

Un cultivo ajeno o inexistente responde **403** (no revela qué ids existen). Una ruta
inexistente responde **404**.

## Reglas de negocio

- **Umbrales:** uno por cultivo y variable; si ya existe se actualiza. Mínimo ≤ máximo y dentro de los rangos físicos (`RangoFisico`).
- **Alertas:** se agrupan en episodios (`abierta`/`cerrada`) por cultivo, variable y dirección (`bajo`/`alto`), con severidad (`leve`/`moderada`/`critica`) y cierre automático al regresar al rango. Sin umbral no hay alerta.
- **Indicadores de gestión (D2/D3):**
  - *% de lecturas dentro de rango (7 días):* `dentroDeRango / totalConUmbral * 100` (1 decimal) sobre lecturas con umbral configurado.
  - *Tiempo medio de cierre de alertas:* promedio entre `fecha_alerta` y `fecha_cierre` de los episodios cerrados (extensible a `fecha_atencion` al integrar B2).
  - *Disponibilidad de nodos:* `nodosEnLinea / nodosActivos * 100` (1 decimal), global y por cultivo.
  - *Tendencia semanal:* compara el promedio del periodo consultado (o últimos 7 días) frente a los 7 días inmediatamente anteriores (`SUBE` > +2 %, `BAJA` < −2 %, `ESTABLE` dentro de ±2 %, o `SIN_REFERENCIA`).
- **Accesos:** un cultivo siempre tiene al menos un administrador; no se puede quitar ni
  degradar al último.
- **Nodos:** un nodo nuevo nace con token aleatorio cifrado con BCrypt y un sensor por cada tipo del catálogo. Puede estar en
  varios cultivos; al eliminar un cultivo, sus nodos exclusivos se eliminan con sus
  sensores y lecturas, y los compartidos se conservan.
- **Histórico y reportes:** "desde" y "hasta" son opcionales; si "desde" es posterior a "hasta" se
  muestra un mensaje en lugar de un error. La descarga del reporte integral registra `REPORTE_EXPORTADO` en auditoría.
- **Simulador:** usa el rango del umbral si existe, o rangos plausibles por variable si no.
  Con umbral, cerca del 20 % de los valores salen fuera de rango.
