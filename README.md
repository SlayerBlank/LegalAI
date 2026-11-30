# LegalAI

https://drive.google.com/drive/folders/1o-SQW3EfJiQexi0UdQpDtcrRRTtK_vR1 

LegalAI es una plataforma web orientada a apoyar a profesionales del derecho en la gestión y análisis de información jurídica.

El proyecto busca centralizar expedientes, clientes y documentos legales en un solo entorno, incorporando herramientas de inteligencia artificial que faciliten la consulta y comprensión de la información almacenada.

## Propósito

En el trabajo jurídico es común manejar grandes cantidades de documentos, expedientes e información relacionada con distintos clientes y casos.

LegalAI busca facilitar este proceso mediante una plataforma que permita organizar la información y aprovechar inteligencia artificial como herramienta de apoyo para consultar documentos y obtener información relevante de manera más rápida.

La plataforma está diseñada como un sistema de asistencia. Las respuestas generadas por inteligencia artificial sirven como apoyo y no reemplazan el análisis ni el criterio profesional del abogado.

## ¿Qué permite hacer LegalAI?

LegalAI permite:

- Registrar y administrar usuarios.
- Gestionar clientes.
- Crear y administrar expedientes.
- Registrar y cargar documentos PDF.
- Extraer el contenido textual de documentos.
- Preparar documentos para su análisis mediante inteligencia artificial.
- Realizar consultas sobre los documentos almacenados.
- Mantener conversaciones relacionadas con los expedientes.
- Utilizar información relevante de los documentos como contexto para las respuestas de IA.
- Consultar las fuentes utilizadas en las respuestas.
- Descargar documentos almacenados.
- Mantener un registro de determinadas acciones realizadas dentro del sistema.

## Inteligencia Artificial

LegalAI incorpora inteligencia artificial para trabajar con la información contenida en los documentos del usuario.

Los documentos pueden ser procesados y divididos en fragmentos que posteriormente son utilizados para localizar información relacionada con una consulta.

De esta manera, el sistema puede generar respuestas utilizando como contexto los documentos asociados al usuario y mostrar las fuentes relacionadas con la información utilizada.

Esto permite que la inteligencia artificial funcione como una herramienta de apoyo sobre documentación concreta, en lugar de depender únicamente de conocimiento general.

## Seguridad y privacidad

La plataforma busca mantener separada la información perteneciente a cada usuario.

Los clientes, expedientes, documentos y conversaciones están asociados a sus respectivos propietarios, evitando que un usuario pueda acceder directamente a información perteneciente a otro.

El acceso a las funcionalidades protegidas se realiza mediante autenticación.

## CORS para Render y Railway

Configurar en el servicio backend de Railway, sin comillas:

```dotenv
CORS_ALLOWED_ORIGINS=https://legalai-frontend-bnd5.onrender.com,http://localhost:3000,http://localhost:5173,http://localhost:4200
```

La variable existente reemplaza los valores predeterminados; por eso incluye los
orígenes locales. La propiedad `app.cors.allowed-origins`, si se configura por separado,
tiene prioridad. Usar orígenes exactos, sin rutas ni barra final. Sin configuración,
solo se permiten los tres orígenes locales anteriores.

Después de desplegar estos cambios y la variable, verificar en PowerShell:

```powershell
curl.exe -i -X OPTIONS "https://legalai-arqweb-01eb.up.railway.app/api/auth/login" -H "Origin: https://legalai-frontend-bnd5.onrender.com" -H "Access-Control-Request-Method: POST" -H "Access-Control-Request-Headers: authorization,content-type"
```

Se espera HTTP 200, `Access-Control-Allow-Origin` con el dominio exacto de Render,
`Access-Control-Allow-Methods` incluyendo POST y `Access-Control-Allow-Headers`
incluyendo authorization y content-type. Repetir cambiando ruta y método para:

- Registro: `POST /api/auth/register`.
- Usuario autenticado: `GET /api/users/me`.
- Carga: `POST /api/cases/{caseId}/documents/upload`.
- Descarga: `GET /api/documents/{documentId}/download`.
- Edición de chat: `PATCH /api/chat/sessions/{sessionId}`.

Un origen ajeno debe recibir 403 sin `Access-Control-Allow-Origin`.
Con una cuenta de prueba, comprobar desde Render registro, login, consulta autenticada,
carga multipart y descarga de un documento propio. Las respuestas exponen
`Content-Disposition` y `X-Request-Id` cuando estén presentes; CORS no genera esas
cabeceras. Las rutas protegidas siguen requiriendo JWT.

Validación local: `./mvnw verify` (Windows: `.\mvnw.cmd verify`).
`CorsSecurityTest` prueba la cadena real de seguridad con endpoints de prueba y servicios
simulados; no sustituye la comprobación funcional en producción con una cuenta válida.

## Checklist de despliegue (Railway)

### 1. Base de datos PostgreSQL con pgvector
La búsqueda semántica, el chat con IA y las fuentes requieren la extensión `vector`.
Usar una base que la soporte (por ejemplo, la plantilla pgvector de Railway).

### 2. Migraciones
Hibernate (`ddl-auto=update`) crea tablas y columnas, pero **no** actualiza restricciones
ni crea la extensión `vector`. Ejecutar en orden los scripts de `database/migrations/`,
una sola vez por base:

| Orden | Script | Qué hace |
|---|---|---|
| 1 | `20260929_drop_legacy_documents_processed.sql` | Elimina la columna antigua de documentos procesados |
| 2 | `20260930_document_text_processing.sql` | Texto extraído y restricción de `processing_status` (UPLOADED, PROCESSING, PROCESSED, ERROR) |
| 3 | `20261001_document_chunks.sql` | Tabla de fragmentos |
| 4 | `20261002_chunk_embeddings.sql` | `CREATE EXTENSION vector` y columna `embedding vector(768)` |
| 5 | `20261003_chat_sessions_documents.sql` | Chat persistente: alcance opcional por documento, mensajes ligados a su sesión, idempotencia de reintentos y borrado en cascada |
| 6 | `20261004_citations_document_retention.sql` | Conserva las citas al eliminar documentos |
| 7 | `20261027_drop_legacy_users_active.sql` | **Opcional y destructiva:** elimina la columna antigua `active` de usuarios. Ejecutar solo con aprobación del equipo y después de un respaldo, como indica el propio script |

Si `processing_status` conserva una restricción antigua (solo UPLOADED y ERROR),
"Procesar documento" falla al guardar el estado PROCESSED; el script 2 la corrige.

### 3. Variables de entorno del servicio backend
| Variable | Obligatoria | Uso |
|---|---|---|
| `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` | Sí | Conexión a PostgreSQL |
| `JWT_SECRET` | Sí | Firma de los tokens |
| `GEMINI_API_KEY` | Sí | IA: chat, borradores, resúmenes y embeddings |
| `CORS_ALLOWED_ORIGINS` | Sí | Dominio del frontend (ver sección anterior) |
| `LEGALAI_STORAGE_PATH` | Sí | Ruta de un **Volume** persistente para los PDF |
| `LEGALAI_ADMIN_EMAIL` | No | Correo de la cuenta que recibe el rol ADMIN al iniciar |

Los secretos se configuran solo en Railway; nunca se suben al repositorio.

### 4. Primer administrador
Al iniciar, la aplicación crea los roles `ADMIN` y `USER` si no existen (`RolesBootstrap`).
Para tener un administrador:

1. Registrar la cuenta desde el frontend o con `POST /api/auth/register` (queda con rol USER).
2. Definir `LEGALAI_ADMIN_EMAIL` con ese correo y reiniciar el servicio.
3. Iniciar sesión de nuevo: el token nuevo incluye el rol ADMIN.

La variable no crea cuentas ni contraseñas; si el correo no está registrado, solo se
registra una advertencia en el log.

### 5. Verificación posterior
Smoke test con una cuenta de prueba: registro/login → cliente → expediente → subir PDF →
preparación → chat con fuentes → citas → descarga. Con la cuenta ADMIN: usuarios, roles,
auditoría y los reportes del frontend.

## Tecnologías principales

El backend de LegalAI ha sido desarrollado principalmente utilizando:

- Java 21
- Spring Boot
- Spring Security
- PostgreSQL
- Maven
- JWT
- Swagger / OpenAPI
- Gemini
- PDFBox
- pgvector

## Estado del proyecto

LegalAI es un proyecto académico actualmente orientado al desarrollo y validación de una plataforma de apoyo para profesionales del derecho.

El sistema cuenta con funcionalidades para la gestión de usuarios, clientes, expedientes y documentos, además del procesamiento de documentos y herramientas de consulta apoyadas por inteligencia artificial.

## Objetivo

El objetivo de LegalAI es demostrar cómo tecnologías modernas de desarrollo de software e inteligencia artificial pueden integrarse para facilitar la gestión de información jurídica, manteniendo al profesional del derecho como responsable final de la interpretación y toma de decisiones.
