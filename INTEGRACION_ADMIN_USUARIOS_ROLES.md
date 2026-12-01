# Integración: administración de usuarios y roles

## Alcance

Backend Spring Boot. Se agregan creación administrativa y cambio de rol. Se conserva el registro público, la edición de perfil, la baja lógica y el catálogo de roles. No se implementa reactivación, no cambia la arquitectura JWT ni se modifica el frontend.

El registro público asigna `LAWYER`. Los roles fundamentales son `ADMIN` y `LAWYER`. Las referencias `USER` del chat/IA permanecen intactas.

## Autenticación

Enviar `Authorization: Bearer <accessToken>` y `Content-Type: application/json`.

Ambos endpoints nuevos requieren usuario `ACTIVE` y autoridad `ROLE_ADMIN`. Spring Security protege las rutas `/api/users/**`; los métodos del servicio también usan `@PreAuthorize`. No se devuelve JWT ni se cambia la sesión del administrador en estos endpoints.

Los IDs se obtienen de las respuestas del backend: no asumir que ADMIN=1 o LAWYER=2. Cada usuario tiene un único rol.

## POST /api/users

Solicitud completa:

```json
{
  "fullName": "Ana Pérez",
  "email": "ana@example.com",
  "password": "ClaveEjemplo123",
  "roleId": 2
}
```

- Todos los campos son obligatorios. Nombre: no vacío y máximo 150 caracteres; se guarda sin espacios exteriores.
- Correo: formato válido, máximo 150 caracteres; se normaliza a minúsculas y sin espacios exteriores después de validar. Se recomienda enviarlo ya sin espacios. Se comprueba duplicidad sin distinguir mayúsculas, también entre usuarios inactivos.
- Contraseña: no vacía, 8–100 caracteres según Bean Validation y máximo efectivo de 72 bytes UTF-8. Se usa el `PasswordEncoder` BCrypt existente. No se recorta la contraseña.
- `roleId`: entero positivo y rol existente. Se permite asignar ADMIN, LAWYER u otro rol existente.
- El estado inicial siempre es `ACTIVE`. No se aceptan propiedades adicionales como `status`, `roleName` o `userId`.

Respuesta `201 Created`, cuerpo completo (IDs y fechas ilustrativos):

```json
{
  "userId": 10,
  "roleId": 2,
  "roleName": "LAWYER",
  "fullName": "Ana Pérez",
  "email": "ana@example.com",
  "status": "ACTIVE",
  "createdAt": "2026-12-01T10:00:00",
  "updatedAt": "2026-12-01T10:00:00"
}
```

No contiene `password`, `passwordHash`, `accessToken` ni `tokenType`. El frontend debe conservar su sesión actual y agregar/recargar el usuario de la respuesta. No debe usar el flujo público que almacena una nueva sesión.

## PATCH /api/users/{id}/role

Solicitud completa:

```json
{
  "roleId": 3
}
```

`id` y `roleId` deben ser positivos. El usuario y el rol deben existir. Solo se acepta `roleId`.

Respuesta `200 OK`, cuerpo completo:

```json
{
  "userId": 10,
  "roleId": 3,
  "roleName": "REVIEWER",
  "fullName": "Ana Pérez",
  "email": "ana@example.com",
  "status": "ACTIVE",
  "createdAt": "2026-12-01T10:00:00",
  "updatedAt": "2026-12-01T10:05:00"
}
```

- Cambia la relación con el rol y el timestamp automático `updatedAt`; conserva correo, contraseña, nombre, estado, fecha de creación y demás relaciones.
- Se permite cambiar el rol de un usuario inactivo, sin reactivarlo.
- No se permite operar sobre el propio rol, incluso enviando el rol actual: `409`.
- No se permite degradar al último ADMIN activo: `409`.
- Asignar a otro usuario su mismo rol devuelve `200` sin escritura ni evento de auditoría nuevo.
- No cambia `PUT /api/users/{id}`: sigue aceptando exclusivamente `{ "fullName": "...", "email": "correo-actual" }`; no puede cambiar correo, rol, estado o contraseña.

## Errores

Formato existente, sin credenciales:

```json
{
  "timestamp": "2026-12-01T10:00:00",
  "status": 409,
  "error": "Conflict",
  "message": "El correo ya esta registrado",
  "path": "/api/users"
}
```

| Código | POST /api/users | PATCH /api/users/{id}/role |
|---|---|---|
| 201 | Usuario creado | No aplica |
| 200 | No aplica | Rol actualizado o mismo rol de otro usuario |
| 400 | Campos inválidos/adicionales, contraseña fuera de límites, roleId no positivo | JSON/campos/IDs inválidos o adicionales |
| 401 | Token ausente, inválido o expirado; usuario no habilitado | Igual |
| 403 | Usuario sin ADMIN, o administrador degradado mientras esperaba el bloqueo | Igual |
| 404 | Rol seleccionado inexistente; rol fundamental ADMIN ausente | Usuario o rol inexistente; rol fundamental ADMIN ausente |
| 409 | Correo ocupado, incluidos inactivos, o conflicto de integridad | Rol propio, último administrador activo o conflicto de integridad |
| 500 | Error interno según manejador existente | Igual |

Los errores de validación ocurren antes de ejecutar el servicio. No depender del orden de errores cuando una solicitud contiene varios problemas.

## Roles y registro público

`GET /api/roles` (ADMIN) devuelve un array directo:

```json
[
  { "roleId": 1, "name": "ADMIN", "description": "Administrador" },
  { "roleId": 2, "name": "LAWYER", "description": "Abogado" },
  { "roleId": 3, "name": "REVIEWER", "description": null }
]
```

Usar esta consulta para los selectores de creación/cambio de rol. Se conserva el CRUD del catálogo: `POST /api/roles`, `GET /api/roles/{id}`, `PUT /api/roles/{id}`, `DELETE /api/roles/{id}`. Crear un rol no configura permisos adicionales. ADMIN y LAWYER no pueden crearse manualmente, renombrarse ni eliminarse por este CRUD; sus descripciones sí pueden editarse. Tampoco se puede renombrar/eliminar un rol asociado a usuarios, incluidos inactivos.

`POST /api/auth/register` sigue siendo público, devuelve `201` con `AuthResponseDTO` y asigna LAWYER automáticamente:

```json
{
  "fullName": "Ana Pérez",
  "email": "ana@example.com",
  "password": "ClaveEjemplo123"
}
```

El registro público rechaza campos adicionales (`roleId`, `roleName`, `status`, etc.) con `400`. Si LAWYER no existe, el mecanismo existente de inserción idempotente crea LAWYER; ya no inserta USER. La respuesta pública conserva su forma `{ "tokenType": "Bearer", "accessToken": "<JWT>", "user": { ...UsuarioResponseDTO } }`. Este flujo no debe reutilizarse para altas administrativas.

## Concurrencia, JWT y auditoría

Las dos operaciones nuevas usan transacciones READ_COMMITTED. Primero bloquean la fila de rol ADMIN con PESSIMISTIC_WRITE, que actúa como punto común de serialización. Después revalidan el usuario solicitante desde persistencia, bloquean el rol seleccionado y, en el cambio, el usuario destino. El conteo de ADMIN activos se realiza después del bloqueo común y antes de modificar la relación.

Así, si dos administradores intentan degradarse entre sí, la segunda operación espera, vuelve a leer el rol del solicitante y falla con `403` si este ya fue degradado. El bloqueo se conserva hasta commit/rollback. La baja existente impide desactivar administradores. Las garantías corresponden a operaciones de la aplicación; escrituras SQL externas deben respetar las mismas invariantes.

No cambia el JWT. El filtro existente valida firma y caducidad y consulta el estado y rol en cada petición: un JWT ya emitido aplica el rol actualizado en la siguiente petición. Una petición ya en curso puede haber superado su autorización; los nuevos endpoints revalidan al actor después del bloqueo. El frontend debe refrescar `/api/users/me` cuando corresponda y tratar `401`/`403`; su perfil en memoria no se actualiza mediante notificaciones.

Auditoría en la misma transacción:

| Acción | Actor | entityType / entityId | Detalles |
|---|---|---|---|
| CREATE_USER | Administrador autenticado | Usuario / ID creado | roleId asignado |
| CHANGE_USER_ROLE | Administrador autenticado | Usuario / ID modificado | roleId anterior y nuevo |

No se registran contraseñas, hashes o tokens. Un fallo de auditoría revierte la operación.

## Prueba manual con Swagger

Realizarla solo en un entorno local/de pruebas con datos desechables; los pasos POST/PATCH sí escriben en ese entorno. No se ejecutaron estos pasos contra servicios reales durante la implementación.

1. Abrir `/swagger-ui/index.html` del backend de pruebas.
2. Ejecutar `POST /api/auth/login` con una cuenta ADMIN activa existente. No es necesario ni se agrega un endpoint de bootstrap de administradores.
3. Copiar `accessToken`, pulsar **Authorize** y pegar el token en el esquema Bearer Token (sin duplicar el prefijo Bearer).
4. Ejecutar `GET /api/roles` y tomar los IDs reales.
5. Ejecutar `POST /api/users` con el JSON documentado y correo nuevo. Comprobar `201`, rol, ACTIVE y ausencia de credenciales/token.
6. Usar el `userId` devuelto en `PATCH /api/users/{id}/role`, con otro rol existente; comprobar `200` y conservación de perfil/estado.
7. Comprobar correo duplicado (`409`), rol inexistente (`404`), contraseña inválida (`400`) y propio ID (`409`).
8. Autorizar como LAWYER y comprobar `403` en ambos endpoints; quitar autorización y comprobar `401`.
9. Para comprobar actualización JWT: autenticar a un segundo ADMIN, conservar su token, cambiar su rol desde el primero y volver a solicitar `/api/users` con el token conservado: debe recibir `403`; `/api/users/me` debe mostrar el rol nuevo.
10. Comprobar registro público sin roleId: debe devolver LAWYER. Enviar roleId debe devolver `400`.

## Archivos

Nuevos:

- `src/main/java/pe/edu/upc/legalai/dtos/request/UsuarioCreateRequestDTO.java`
- `src/main/java/pe/edu/upc/legalai/dtos/request/UsuarioRoleUpdateRequestDTO.java`
- `src/test/java/pe/edu/upc/legalai/UsuarioAdministracionServiceTest.java`
- `src/test/java/pe/edu/upc/legalai/UsuarioAdministracionSecurityTest.java`
- `src/test/java/pe/edu/upc/legalai/UsuarioAdministracionConcurrencyTest.java`
- `INTEGRACION_ADMIN_USUARIOS_ROLES.md`

Modificados (bajo `src/main/java/pe/edu/upc/legalai/`):

- `controllers/UsuarioController.java`, `AuthController.java`, `RolController.java`
- `dtos/request/AuthRegisterRequestDTO.java`, `RolRequestDTO.java`
- `servicesinterfaces/IUsuarioService.java`
- `servicesimplements/UsuarioServiceImplement.java`, `AuthServiceImpl.java`, `RolServiceImplement.java`
- `repositories/IUsuarioRepository.java`, `IRolRepository.java`

Pruebas ajustadas (bajo `src/test/java/pe/edu/upc/legalai/`): `AuthServiceImplTest.java`, `RolServiceImplTest.java`, `UsuarioServiceImplTest.java`, `CorsSecurityTest.java`, `AuditLogServiceImplTest.java`.

`pom.xml` agrega H2 exclusivamente con scope test para pruebas de concurrencia/persistencia aisladas. No se modifican entidades, configuración JWT o reglas de seguridad existentes: las reglas actuales ya cubren los endpoints nuevos.

## Verificación y límites

Las pruebas de seguridad usan la cadena real de Spring Security, proxies de autorización y JWT firmado; los repositorios son simulados. Las pruebas de concurrencia usan repositorios JPA, transacciones y bloqueos reales contra H2 efímera en modo PostgreSQL, sin cargar configuración productiva ni dotenv. Verifican degradaciones cruzadas, persistencia de al menos un ADMIN, reversión por fallo de auditoría y duplicados inactivos.

La suite no equivale a una prueba contra PostgreSQL desplegado. No se han modificado bases reales ni despliegues. No se ha implementado reactivación ni revocación/versionado de tokens.

No se necesita un script SQL para estos endpoints: se reutilizan users.role_id y las entidades existentes. Se parte de la condición indicada de que USER ya fue renombrado a LAWYER en la tabla. No se ejecuta ni se incluye una migración automática de datos; ambientes antiguos que aún tengan USER requieren una revisión y migración separada antes de adoptar esta versión. El CRUD permite nombres de roles personalizados: no se agrega una prohibición general al nombre histórico USER.

El bloqueo común serializa altas administrativas y cambios de rol, lo que favorece integridad sobre rendimiento en operaciones administrativas. El correo permanece inmutable y la baja sigue siendo lógica. La validación adicional del registro público puede requerir corregir clientes que enviaban propiedades fuera de su contrato.

Resultados reales del 2026-12-01 (Java 21, Maven Wrapper):

```text
./mvnw.cmd -B verify
Tests run: 210, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

El ciclo verify completó compilación, suite completa, empaquetado y repackage de Spring Boot. Artefacto: `target/LegalAI-0.0.1-SNAPSHOT.jar`. Registro de ejecución local: `target/admin-backend-verify.log`; reportes por clase: `target/surefire-reports/`.

Pruebas nuevas: 13 casos de servicio, 10 de HTTP/seguridad y 3 de persistencia/concurrencia. El resto de la suite también pasó. Se observaron avisos de Mockito sobre carga dinámica del agente y de Spring Security sobre AuthenticationProvider explícito; no impidieron la ejecución.
