# Evidencias técnicas del backend LegalAI — Trabajo Final TB2

Curso: Arquitectura de Aplicaciones Web, UPC. Fecha de auditoría: 29 de noviembre de 2026. Alcance: **4.1. Software Deployment Configuration**, **4.2.3. Sprint 3** y **4.2.4. Sprint 4**.

## Criterio de evidencia y alcance

Se inspeccionaron archivos del repositorio, referencias e historial Git disponibles localmente y artefactos preexistentes de `target`. No se ejecutaron compilaciones, pruebas, aplicación, SQL, peticiones HTTP, comandos de Railway, commits, push ni cambios de configuración. La única escritura de esta auditoría es este documento. No se inspeccionó el contenido de documentos privados en `uploads` ni se reproducen valores de secretos.

La revisión corresponde a `main`, HEAD `cdb69ca323ec628eb46bd590a83467ed9c05b0d6`. El árbol versionado estaba limpio al comenzar. `origin/main` local apunta al mismo commit; no se hizo fetch, por lo que esto no certifica el estado remoto actual. Git se utilizó desde su instalación local porque no estaba en PATH.

Convenciones: **I** = implementación localizada y revisada estáticamente; **T** = prueba existente, sin implicar ejecución actual; **R** = resultado conservado en reporte local, sin garantía de correspondencia con HEAD; **H** = evidencia histórica, no contrato actual; **P** = pendiente de confirmar. **Ninguna funcionalidad queda certificada en producción por esta auditoría**. Un título descriptivo extraído del código no sustituye el título oficial ni los criterios de aceptación de una HU.

El README enlaza una carpeta externa de Drive, pero no incorpora su contenido. No existe un catálogo local completo de 70 historias ni un backlog que asigne las HU a Sprint 3 o 4. Las secciones de ambos sprints remiten al inventario común auditable; no se inventa una distribución. Los números de HU presentes en comentarios, documentación y commits se identifican con su procedencia.

## 4.1. Software Deployment Configuration

### 4.1.1. Arquitectura y tecnologías

El backend es un monolito Spring Boot organizado por capas técnicas bajo `pe.edu.upc.legalai`: `controllers` → `servicesinterfaces` → `servicesimplements` → `repositories` → `entities`, con contratos en `dtos/request` y `dtos/response`. `configs` contiene configuración de Gemini, embeddings, RAG, chat y ModelMapper; `securities` concentra seguridad HTTP, JWT, CORS y Swagger; `exceptions` contiene excepciones y traducción global a HTTP. Hay una excepción deliberada al acceso JPA: `ChunkEmbeddingRepository` usa `JdbcTemplate` y SQL nativo para pgvector. WebFlux se usa para `WebClient`; la API pública utiliza controladores MVC y seguridad servlet, no constituye por ello un backend completamente reactivo.

| Tecnología | Versión comprobable en fuentes | Alcance de la afirmación |
|---|---|---|
| Aplicación | `pe.edu.upc:LegalAI:0.0.1-SNAPSHOT` | `pom.xml` |
| Java | 21 | Nivel declarado; proveedor y parche del runtime productivo desconocidos |
| Spring Boot | 4.1.1 | Parent del POM actual |
| Maven | 3.9.16 | Distribución fijada en `.mvn/wrapper/maven-wrapper.properties` |
| Maven Wrapper | 3.3.4 | `wrapperVersion`; no confundir con versión de Maven |
| PDFBox | 3.0.8 | Dependencia explícita |
| spring-dotenv | 4.0.0 | Dependencia explícita; no equivale a variables cargadas efectivamente |
| ModelMapper | 3.2.6 | Dependencia explícita |
| springdoc OpenAPI WebMVC UI | 3.0.3 | Dependencia explícita |
| Spring WebMVC, WebFlux, Security, Data JPA, Validation, DevTools, Test | Gestionadas por parent 4.1.1 | No todas tienen la misma versión interna; ver artefacto local en anexo |
| PostgreSQL JDBC, Lombok, Hibernate y transitivas | Sin versión explícita en el POM raíz | No confundir driver con servidor; anexo distingue JAR preexistente |
| PostgreSQL servidor | No fijado en configuración versionada | `docs/MIGRACION_USERS_ACTIVE.md` declara PostgreSQL 18 **local**; parche y producción pendientes |
| pgvector | No fijada | SQL exige extensión `vector`; versión instalada desconocida |
| JWT | Implementación propia HS256 con JCA | No se declara jjwt ni otra biblioteca JWT |

Los modelos configurados por defecto son `gemini-3.5-flash-lite`, fallback `gemini-3.5-flash` y embeddings `gemini-embedding-001`. Son **identificadores en código**, no una verificación de disponibilidad, cuota o ejecución del proveedor. La dimensión predeterminada es **768**, coincidente con `vector(768)` en SQL. `EmbeddingSettings` acepta dimensiones 128–3072 y lotes 1–16, pero solo admite el modelo de embeddings indicado. Cambiar la variable de dimensión no transforma la columna existente.

### 4.1.2. Seguridad y aislamiento de datos

`WebSecurityConfig` configura sesiones STATELESS, BCrypt, CSRF deshabilitado y `JwtRequestFilter` antes de `UsernamePasswordAuthenticationFilter`. Permite autenticación, Swagger/OpenAPI, recursos de documentación, `/error` y OPTIONS; las demás rutas requieren autenticación. `GET /api/users/me` se declara antes del matcher administrativo. `/api/users/**`, `/api/roles/**` y `/api/audit-logs/**` requieren `ROLE_ADMIN`. Los servicios administrativos de usuarios/roles usan además seguridad de métodos; auditoría vuelve a comprobar ADMIN en el servicio.

`JwtTokenUtil` firma HS256, exige secreto de al menos 32 bytes, comprueba firma mediante comparación de tiempo constante, `alg`, `typ`, `sub` y expiración. El sujeto es el correo. El tiempo predeterminado es 86400000 ms. `UsuarioDetailsService` y el filtro consultan estado del usuario; una baja lógica INACTIVE impide autenticar un token anterior. Registro asigna USER; crear un rol no lo asigna a usuarios ni añade permisos a la cadena HTTP.

Ownership se implementa mediante consultas que combinan ID con propietario autenticado y comprobaciones de relación cliente–expediente–documento–sesión. Los recursos ajenos suelen responder 404 para no revelar existencia. Esto no equivale a una prueba exhaustiva de ausencia de vulnerabilidades. HU-067 permite consultar pendientes del propio usuario o de otro usuario si se posee ADMIN; no existe un rol técnico ABOGADO exigido por esa ruta. ADMIN no debe interpretarse como bypass universal de ownership en todos los módulos.

Actualización administrativa de usuario: cambia nombre y exige conservar correo; no permite modificar contraseña, rol ni estado. Baja de administradores o de la cuenta actual produce conflicto. Roles ADMIN/USER están protegidos y un rol asignado no se elimina. Fuente: servicios de usuarios/roles y `docs/USUARIOS_ROLES_CITACIONES_IA.md`.

### 4.1.3. Documentos, almacenamiento e inteligencia artificial

El upload multipart valida PDF y tamaño, guarda el archivo con identificador aleatorio en filesystem y registra metadatos/auditoría. `DocumentStorage` normaliza rutas y verifica procedencia mediante registro `UPLOAD_DOCUMENT`; registrar metadatos con `storageUrl` no equivale a subir un archivo descargable. PDFBox extrae texto; no hay motor OCR identificado. Un escaneado sin texto produce error. El procesamiento maneja estados UPLOADED, PROCESSING, PROCESSED y ERROR; permite reintentar PROCESSING antiguo según el contrato de diez minutos.

`DocumentoPreparationServiceImpl` coordina extracción, fragmentación y embeddings. `CharacterChunker` usa caracteres: tamaño 2500 y solapamiento 300 por defecto, no tokens. `GeminiEmbeddingServiceImpl` llama al proveedor; `ChunkEmbeddingRepository` persiste vectores y modelo. Recuperación semántica aplica distancia coseno `<=>`, filtros por propietario, documento/expediente, modelo, dimensión y norma no nula. No se identificó creación de índice HNSW/IVFFlat en las migraciones existentes.

Chat utiliza sesiones y mensajes persistentes, comprueba ownership y alcance documental, ejecuta RAG y guarda respuesta y referencias mediante `ChatStore`. `RAGServiceImpl` recupera fragmentos, construye contexto limitado a 12000 caracteres y llama a Gemini si hay fuentes. Sin contexto devuelve un mensaje fijo de insuficiencia documental, sin generar una respuesta con Gemini. El topK de RAG es 1–10; búsqueda semántica pública permite 1–20. El historial predeterminado está limitado a diez mensajes y la reformulación es heurística. Los prompts tratan documentos e historial como datos no confiables; esto es una medida implementada, no una garantía absoluta contra prompt injection.

Las citaciones se guardan como fuentes documentales consultadas (`CONSULTED_FRAGMENTS`), con chunk, documento y score. No son validación de jurisprudencia ni certificación de que cada frase del modelo use todas las fuentes. `relevanceScore = 1 - distancia` no es porcentaje de confianza. `documentId` puede quedar null por retención tras eliminación y `chunkId` puede ser una referencia histórica.

| Funcionalidad | Comportamiento actual | Distinción técnica |
|---|---|---|
| POST `/api/summaries`, omitiendo `content` | `LegalRecordGenerationService.complete` llama `IAService.generarRespuestaDocumental` | Generación real implementada; documento requiere texto; expediente reúne hasta 24000 caracteres por orden de ID |
| POST `/api/drafts`, omitiendo `content` | Exige `draftType` y `prompt`; genera desde título/descripción de expediente propio e instrucciones | Generación real implementada, pero no recuperación vectorial ni lectura de todos los PDF |
| POST de summaries/drafts con `content` | La preparación generativa retorna sin llamar a IA y el servicio persiste contenido | CRUD de contenido manual |
| PUT de summaries/drafts | Requiere contenido para el grupo `RecordUpdate` | Edición CRUD, no regeneración |
| Envío de mensaje de chat | Recuperación vectorial, contexto, Gemini y persistencia | Flujo generativo RAG si hay contexto |
| Embeddings y búsqueda semántica | Vectorización y ranking de fragmentos | IA no generativa de texto |
| PDFBox, chunks, citaciones GET, conteos y filtros | Extracción determinista, persistencia o consulta | No son generación de lenguaje |

`GeminiIAServiceImpl` usa REST `generateContent` con `x-goog-api-key`; ante HTTP 429/503 intenta tres veces el modelo principal (pausas de 1 y 2 segundos) y luego fallback. No es fallback universal para cualquier error. El código traduce indisponibilidad IA/embeddings/RAG a 503. No se hicieron llamadas al proveedor en esta auditoría.

### 4.1.4. Repositorio, Railway, perfiles y direcciones

Repositorio registrado en origin: https://github.com/SlayerBlank/LegalAI.git. Rama inspeccionada: `main`. **Rama conectada a Railway: pendiente**; ni origin/main ni los mensajes que mencionan despliegue prueban la configuración del servicio.

No se localizaron `railway.json`, `railway.toml`, Dockerfile, `nixpacks.toml`, Procfile ni workflow versionado que defina despliegue. Tampoco hay manifiesto de volumen, imagen/versionado de PostgreSQL, región, replicas, healthcheck, ID de servicio, ejecución de migraciones o certificado de deployment SUCCESS. No se consultó la cuenta Railway.

| Dirección | Evidencia y estado |
|---|---|
| `https://legalai-arqweb-01eb.up.railway.app` | URL declarada en README; disponibilidad actual no verificada |
| `https://legalai-arqweb-01eb.up.railway.app/swagger-ui/index.html` | Ruta derivada de springdoc y base documentada; no respuesta HTTP observada |
| `https://legalai-arqweb-01eb.up.railway.app/v3/api-docs` | Ruta OpenAPI derivada y permitida por seguridad; no descargada |
| `https://legalai-arqweb-01eb.up.railway.app/v3/api-docs.yaml` | Ruta permitida; no verificada en runtime |
| `https://legalai-frontend-bnd5.onrender.com` | Origen frontend declarado en README; aplicación no inspeccionada |

`spring.profiles.active` usa `SPRING_PROFILES_ACTIVE` con valor predeterminado `local`. Existe un `application-local.properties` en este workspace, ignorado por Git, con configuración local explícita; sus valores sensibles se omiten. Puede sobrescribir propiedades base al activar local. No hay `application-prod.properties` ni `application-production.properties`. Usar `production` en un entorno nuevo evita cargar el archivo local, pero no agrega configuración productiva propia.

### 4.1.5. Variables de entorno

La obligatoriedad siguiente expresa requisitos del código y del procedimiento propuesto; no certifica que estén configuradas en Railway. Las propiedades equivalentes de Spring pueden suministrarse por otros mecanismos. No se muestran valores secretos.

| Variable | Finalidad / valor no sensible por defecto | Obligatoriedad |
|---|---|---|
| `DB_HOST` | Host JDBC; localhost | Necesaria para BD remota salvo URL Spring equivalente |
| `DB_PORT` | Puerto; 5432 | Opcional si coincide |
| `DB_NAME` | Base; LegalBD | Necesaria si el nombre remoto difiere |
| `DB_USERNAME` | Usuario JDBC | Necesaria para credenciales remotas |
| `DB_PASSWORD` | Contraseña JDBC; valor omitido | Necesaria cuando la BD exige contraseña |
| `JWT_SECRET` | Firma HS256 | Obligatoria fuera de configuración local; al menos 32 bytes |
| `JWT_EXPIRATION_MS` | Vigencia; 86400000 | Opcional; validación mínima 1000 |
| `SPRING_PROFILES_ACTIVE` | Perfil; local | Configurar explícitamente para producción |
| `GEMINI_API_KEY` | Credencial de generación y embeddings | Necesaria para IA; no impide necesariamente crear el bean sin clave, falla al invocarlo |
| `GEMINI_MODEL` | gemini-3.5-flash-lite | Opcional; confirmar disponibilidad con proveedor |
| `GEMINI_FALLBACK_MODEL` | gemini-3.5-flash | Opcional |
| `GEMINI_BASE_URL` | https://generativelanguage.googleapis.com/v1beta | Opcional |
| `GEMINI_CONNECT_TIMEOUT` | 5s | Opcional, positivo |
| `GEMINI_REQUEST_TIMEOUT` | 30s | Opcional, positivo |
| `GEMINI_EMBEDDING_MODEL` | gemini-embedding-001 | Opcional; código rechaza otro modelo |
| `LEGALAI_EMBEDDING_DIMENSION` | 768 | Opcional; debe coincidir con columna vector |
| `LEGALAI_EMBEDDING_BATCH_SIZE` | 1 | Opcional; 1–16 |
| `LEGALAI_STORAGE_PATH` | uploads | Configurar ruta absoluta de volumen para persistencia en despliegue |
| `LEGALAI_MAX_FILE_SIZE` | 10MB | Opcional |
| `LEGALAI_MAX_REQUEST_SIZE` | 12MB | Opcional |
| `LEGALAI_CHUNK_SIZE` | 2500 caracteres | Opcional |
| `LEGALAI_CHUNK_OVERLAP` | 300 caracteres | Opcional |
| `LEGALAI_RAG_TOP_K` | 5 | Opcional |
| `LEGALAI_RAG_MAX_CONTEXT_CHARS` | 12000 | Opcional |
| `LEGALAI_RAG_MAX_COSINE_DISTANCE` | Vacío, sin umbral configurado | Opcional |
| `LEGALAI_CHAT_MAX_HISTORY_MESSAGES` | 10 | Opcional |
| `LEGALAI_CHAT_MAX_MESSAGE_CHARS` | 2000 | Opcional |
| `LEGALAI_CHAT_DEFAULT_PAGE_SIZE` | 20 | Opcional |
| `LEGALAI_CHAT_MAX_PAGE_SIZE` | 100 | Opcional |
| `LEGALAI_CHAT_QUERY_REWRITE` | heuristic | Opcional |
| `JPA_SHOW_SQL` | false | Opcional |
| `JPA_DDL_AUTO` | update | Opcional; comportamiento de esquema debe planificarse |
| `CORS_ALLOWED_ORIGINS` | Tres localhost: 3000, 5173, 4200 | Necesaria para permitir Render salvo propiedad equivalente |
| `PORT` | No existe enlace explícito `server.port=${PORT}` en fuentes | Debe conectarse al comando de arranque o configurar puerto de servicio |
| `SERVER_PORT` | Propiedad estándar Spring `server.port` | Alternativa operativa; no declarada explícitamente en archivos |

No hay consumo explícito de `DATABASE_URL`, `PGHOST`, `PGUSER` u otras variables automáticas de PostgreSQL de Railway en el archivo base. Se deben mapear a las propiedades/variables anteriores o suministrar una URL JDBC equivalente; una URL `postgresql://...` no debe suponerse idéntica al formato JDBC requerido. SSL y políticas de red de la BD no están fijados por el repositorio.

### 4.1.6. PostgreSQL, migraciones y persistencia

La URL base es JDBC PostgreSQL construida con host, puerto y nombre. Hibernate tiene `ddl-auto=update` por defecto. No se declara Flyway/Liquibase ni una ejecución automática de `database/migrations`. La existencia de SQL no prueba aplicación en Railway.

| Archivo en `database/migrations` | Propósito | Precaución documental |
|---|---|---|
| `20260929_drop_legacy_documents_processed.sql` | Retirar columna histórica de documentos | Solo si esquema previo corresponde |
| `20260930_document_text_processing.sql` | Texto y estado de procesamiento | Revisar prerrequisitos sobre documents |
| `20261001_document_chunks.sql` | Tabla/estructura de fragmentos | Prerrequisito de embeddings |
| `20261002_chunk_embeddings.sql` | `CREATE EXTENSION IF NOT EXISTS vector`, embedding vector(768), modelo | Requiere extensión disponible en servidor y permisos; aborta si dimensión difiere |
| `20261003_chat_sessions_documents.sql` | Relación documental de sesiones | Revisar tablas previas |
| `20261004_citations_document_retention.sql` | Retención de referencias al eliminar documentos | No equivale a fuentes siempre recuperables |
| `20261027_drop_legacy_users_active.sql` | Retirar active obsoleto | Migración condicionada, deliberadamente no idempotente; no ejecutar indiscriminadamente |

La documentación afirma ejecución de la última migración en PostgreSQL local el 27/10/2026, con respaldo y validación. Es una declaración histórica local, no comprobación nueva ni evidencia productiva. El servidor debe disponer de binarios de pgvector; `CREATE EXTENSION` no instala por sí mismo el paquete del sistema. El repositorio no fija imagen de PostgreSQL con pgvector ni automatiza su instalación.

`uploads` está ignorado por Git y el almacenamiento es filesystem, no S3/bucket. Para persistencia entre despliegues debe montarse un volumen y apuntar `LEGALAI_STORAGE_PATH` a ese montaje. No se encontró prueba de que ese volumen exista en Railway. Copiar solo la BD no conserva los PDF; respaldar BD y archivos de forma coordinada.

### 4.1.7. CORS para Render

`CorsConfig` permite GET, POST, PUT, PATCH, DELETE y OPTIONS; headers solicitados libres, credentials habilitado y exposición de `Content-Disposition` y `X-Request-Id`. Orígenes exactos, sin rutas ni barra final. `app.cors.allowed-origins` tiene prioridad sobre `CORS_ALLOWED_ORIGINS`; esta variable reemplaza la lista predeterminada.

Valor no secreto propuesto por README:

```dotenv
CORS_ALLOWED_ORIGINS=https://legalai-frontend-bnd5.onrender.com,http://localhost:3000,http://localhost:5173,http://localhost:4200
```

Preflight documental, **no ejecutado**:

```powershell
curl.exe -i -X OPTIONS "https://legalai-arqweb-01eb.up.railway.app/api/auth/login" -H "Origin: https://legalai-frontend-bnd5.onrender.com" -H "Access-Control-Request-Method: POST" -H "Access-Control-Request-Headers: authorization,content-type"
```

El README espera 200 y cabeceras del origen permitido; origen extraño, 403 sin Allow-Origin. `CorsSecurityTest` ensaya una cadena real de seguridad con servicios simulados; no sustituye ejecución desde Render.

### 4.1.8. Procedimiento reproducible propuesto, no ejecutado

Este procedimiento expresa pasos derivables del repositorio. No es una receta de infraestructura ya validada: faltan imagen/versiones de servidor, esquema inicial completo, configuración efectiva de Railway y pruebas de arranque. Deben resolverse esos puntos para certificar reproducibilidad integral.

1. Clonar el origin indicado y seleccionar el commit auditado para una reproducción de esta versión; confirmar aparte la rama que se conectará a Railway. Instalar JDK 21 y usar el wrapper, sin reutilizar secretos locales.
2. Preparar PostgreSQL aislado con pgvector disponible. Registrar versión exacta e imagen. Crear base/usuario con permisos necesarios. El repositorio no ofrece un bootstrap SQL integral: las entidades JPA y `ddl-auto=update` pueden crear tablas, pero hay que planificar el orden con las migraciones que las presuponen. No arrancar contra producción para usar Hibernate como ensayo de migración.
3. Revisar y aplicar en entorno aislado los SQL que correspondan al esquema observado. Las migraciones de eliminación de columnas legacy son condicionales, no una lista ejecutable ciegamente. Para embeddings, primero document_chunks y luego la migración vector(768); verificar extensión, dimensión y columnas. Registrar resultados sin datos sensibles. No se ejecutó ninguno de estos pasos aquí.
4. Configurar variables DB, JWT, Gemini y perfil `production`. Configurar CORS de Render y ruta absoluta de almacenamiento. Confirmar cuota/modelos y coincidencia entre dimensión de vectores y configuración.
5. Compilar desde raíz: Linux `./mvnw clean package -DskipTests`; Windows `.\mvnw.cmd clean package -DskipTests`. Es un comando propuesto; omite ejecución de tests, no prueba comportamiento. En entorno de validación separado, `./mvnw verify` puede ejecutar los tests. No se ejecutaron en esta auditoría.
6. Conectar GitHub al servicio Railway, elegir explícitamente repositorio/rama, JDK 21 y comandos. Build propuesto `./mvnw clean package -DskipTests`. Arranque Linux propuesto `java -jar target/LegalAI-0.0.1-SNAPSHOT.jar --server.port=$PORT --spring.profiles.active=production`. Railway debe proporcionar PORT al shell; alternativamente configurar SERVER_PORT/puerto fijo coherente. El comando no existe como archivo de despliegue en el repositorio.
7. Montar volumen y enlazar `LEGALAI_STORAGE_PATH`; conectar BD y gestionar secretos en variables del servicio. Registrar dominio y configuración de red. Desplegar solo como actividad futura autorizada, capturando commit, build y estado final del deployment.
8. Verificar logs de arranque sin secretos, Swagger/OpenAPI, preflight y GET autorizado. Las pruebas de registro, upload, proceso, chat y generación escriben datos: realizarlas en staging con datos de prueba y autorización correspondiente. Capturar resultado y versión desplegada antes de afirmar implementación productiva.

## 4.2.3. Sprint 3

### 4.2.3.1. Alcance y trazabilidad

No se encontró asignación documental comprobable de HU o commits al Sprint 3. Por ello, la matriz de 70 identificadores y el inventario de servicios del anexo común mantienen **Sprint pendiente**. No es válido trasladar automáticamente documentos, IA o CRUD a este sprint por su complejidad o fecha.

### 4.2.3.2. Development Evidence for Sprint Review

La tabla Git del anexo común conserva repository, referencias actuales, commit completo, mensaje, cuerpo y fecha de **commit**, además de autor y archivos. Todos quedan pendientes de clasificación para Sprint 3/4. El único mensaje explícito sobre sprints localizado se refiere a correcciones de Sprint 1 y 2; no prueba alcance de Sprint 3.

### 4.2.3.3. Services Documentation Evidence

Usar el inventario común de rutas y DTO reales una vez que el equipo aporte el backlog aprobado. Se documentan todos los endpoints actuales para no perder evidencia por falta de asignación. Los JSON del anexo son ilustrativos y no respuestas obtenidas de producción.

### 4.2.3.4. Execution Evidence

Los reportes locales preexistentes se relacionan en el anexo de pruebas. No se ejecutaron tests durante esta revisión. Las capturas futuras deberán etiquetarse como Sprint 3 únicamente cuando se confirme la asignación de HU; conservar fecha, commit/versión, entorno, solicitud y respuesta, ocultando credenciales y datos personales.

### 4.2.3.5. Team Collaboration Insights

Los aportes se atribuyen a identidades Git literales y archivos modificados, no a nombres de ramas como prueba de autoría personal. Los conteos del anexo indican alcance (`HEAD` frente a `--all`) y distinguen merges. Falta validar equivalencias de alias e integrantes y la colaboración específica del sprint.

## 4.2.4. Sprint 4

### 4.2.4.1. Alcance y trazabilidad

Tampoco se encontró asignación formal al Sprint 4. HU-061 a HU-070 se auditan por solicitud expresa, **sin asumir que pertenezcan a este sprint**. La numeración y semántica presentan vacíos y contradicciones que deben resolverse con la especificación académica.

### 4.2.4.2. Development Evidence for Sprint Review

La tabla Git común incluye consultas avanzadas, pruebas, seguridad, CORS y generación añadida recientemente. Que un commit se integre en main no demuestra despliegue ni su pertenencia a Sprint 4. Los commits históricos de consultas ausentes en HEAD se identifican como evidencia histórica.

### 4.2.4.3. Services Documentation Evidence — consultas avanzadas

Todas las consultas implementadas aquí son GET sin request body. JWT requerido; ADMIN únicamente donde se especifica. Parámetros de fecha se interpretan en los tipos Java indicados, sin atribuirles una zona horaria no configurada. Los repositorios completos de las consultas actuales se reproducen en el anexo para conservar JPQL/Specification/métodos derivados exactos.

| HU | Objetivo comprobable | Endpoint actual / parámetros | Servicio → repositorio | Respuesta y seguridad | Pruebas / estado |
|---|---|---|---|---|---|
| HU-061 | Cantidad de sesiones por expediente; comentario HU-61 y commit e717742 | GET `/api/cases/chat-session-count`; sin filtros | ExpedienteServiceImplement.listarCantidadSesionesPorExpediente → IExpedienteRepository.contarSesionesPorExpediente(userId) | Lista ExpedienteCantidadSesionesResponseDTO; owner autenticado, LEFT JOIN incluye cero | I; no prueba específica de ejecución de JPQL identificada |
| HU-062 | Título y correspondencia no localizados | No identificable de manera verificable | No identificado | No afirmar que sea document-count: está rotulado HU-42 | P; falta catálogo |
| HU-063 | Casos OPEN con datos de abogado, en commit 0025221 | **Ausente en HEAD**; histórica GET `/api/cases/open-with-lawyer` | Histórico listarCasosAbiertosConAbogado; ver anexo histórico | DTO histórico ExpedienteAbiertoConAbogadoResponseDTO, ausente actual | H; no afirmar implementación actual |
| HU-064 | Borradores por expediente, estado y modificación | GET `/api/drafts/filter`; caseId, status, updatedFrom, updatedTo | DraftsServiceImplement.consultarPorExpedienteEstadoYFecha → IDraftsRepository.consultarPorExpedienteEstadoYFecha | Lista DraftsConsultaResponseDTO; creador y propietario coinciden con autenticado; comprueba expediente | I/T: DraftsServiceImplTest; consulta simulada, no SQL real |
| HU-065 | Resúmenes por expediente, tipo y creación | GET `/api/summaries/filter`; caseId, summaryType, createdFrom, createdTo | SummariesServiceImplement.consultarPorExpedienteTipoYFecha → ISummariesRepository.consultarPorExpedienteTipoYFecha | Lista SummariesConsultaResponseDTO; generatedBy y ownership de expediente/documento; coherencia de relaciones | I/T: SummariesServiceImplTest; no ejecución real JPQL |
| HU-066 | Expedientes por estado y apertura | GET `/api/cases`; status, openedFrom, openedTo opcionales | ExpedienteServiceImplement.listarPorEstadoYFecha → IExpedienteRepository.findAll(ExpedienteSpecifications.conFiltros, Sort) | Lista ExpedienteResponseDTO; owner obligatorio en Specification; fechas inclusivas, orden openedAt/caseId DESC | I/T: ExpedienteServiceImplTest y ExpedienteControllerTest |
| HU-067 | Documentos pendientes por abogado | GET `/api/documents/pending-review/{abogadoId}`; status opcional | DocumentoServiceImplement.listarPendientesRevision → IDocumentoRepository.findByExpedienteOwnerUserIdAndProcessingStatusInOrderByCreatedAtAsc | Lista DocumentoPendienteResponseDTO; propio usuario o ADMIN; UPLOADED/PROCESSING/ERROR | I/T: DocumentoServiceImplTest y DocumentoControllerTest; pendiente no significa revisión jurídica |
| HU-068 | Expedientes de cliente por estado y apertura | GET `/api/clients/{clientId}/cases/filter`; status, openedFrom, openedTo obligatorios | ExpedienteServiceImplement.filtrarPorClienteEstadoYFechaApertura → IExpedienteRepository.findByClientClientIdAndOwnerUserIdAndStatusAndOpenedAtBetween | Lista ExpedienteResponseDTO; valida cliente propio y rango; Between inclusivo | I/T: ClienteControllerTest y ExpedienteServiceImplTest |
| HU-069 | Sesiones por expediente y rango de última actividad, commit 0025221 | **Ausente en HEAD**; histórica GET `/api/chat/sessions/filter-by-case-and-date`, caseId/from/to | Histórico ChatServiceImpl.filtrarPorExpedienteYRangoActividad; ver anexo histórico | Lista histórica ChatSessionResponseDTO; no confundir con GET sessions actual que solo recibe caseId/page/size | H; contrato histórico no vigente |
| HU-070 | Auditoría mediante filtros combinados | GET `/api/audit-logs/advanced-search`; userId/action/entityType/from/to opcionales individualmente, mínimo dos; page/size | AuditLogServiceImpl.buscarConsultaAcademica → buscar → IAuditLogRepository.findAll(AuditLogSpecifications.conFiltros, Pageable) | Page de AuditLogResponseDTO; ADMIN en HTTP y servicio; orden createdAt/logId DESC forzado | I/T: AuditLogServiceImplTest; no test HTTP dedicado de esta ruta identificado |

#### Precisiones sobre HU-064, HU-065 y HU-067

Aunque los controladores 064/065 marcan filtros `required=false`, los servicios exigen ID positivo, estado/tipo no vacío y ambas fechas, y rechazan rango invertido. Convierten fecha inicial a inicio del día y final a inicio del día siguiente, usando límite final exclusivo. No confundir obligatoriedad de binding HTTP con obligatoriedad de negocio. Las consultas son igualdad de estado/tipo, no búsqueda parcial. HU-065 usa LEFT JOIN para documentos o expedientes y evita relaciones de distinto propietario o expediente. HU-067 usa procesamiento pendiente, no un campo de revisión jurídica humana.

#### Verificación especial de HU-068

La ruta está en **ClienteController**, no en ExpedienteController. `/api/clients/{clientId}/cases` sigue siendo un listado sin esos filtros; añadir query parameters allí no activa HU-068. En la ruta `/filter`, MVC convierte `status` a EstadoExpediente y fechas ISO LocalDate. El servicio valida rango, obtiene cliente con `findByClientIdAndOwnerUserId` y consulta expedientes con propietario autenticado. No hay orden explícito en el método derivado; no debe prometerse orden cronológico.

Pruebas existentes: `filtrarExpedientesDeClienteDelegaFiltrosHU068`, `filtrarPorClienteEstadoYFechaUsaUsuarioAutenticadoYLimitesInclusivos`, rango invertido, cliente ajeno y lista vacía. Verifican delegación/validación con mocks, no SQL ejecutado contra PostgreSQL. Se espera 200 para consulta válida, 400 para rango invertido/tipo inválido y 404 para cliente ajeno/inexistente, además de 401 sin autenticación. **Advertencia de contrato**: falta un handler específico para `MissingServletRequestParameterException`; el catch-all de Exception puede transformar parámetros obligatorios ausentes en 500. No se ha ejecutado este escenario y no debe certificarse 400 para todos los casos de omisión.

Ejemplo de solicitud ilustrativa: `GET /api/clients/1/cases/filter?status=OPEN&openedFrom=2026-10-01&openedTo=2026-10-31`.

#### Verificación especial de HU-070

La ruta vigente es **`/api/audit-logs/advanced-search`**. `/api/audit-logs` es una búsqueda distinta que admite LocalDateTime y no exige dos filtros. En advanced-search las fechas son LocalDate: se convierten a inicio de día y `LocalTime.MAX`, con comparaciones inclusivas. `action` y `entityType` no vacíos se comparan por igualdad sin distinguir mayúsculas. Dos fechas cuentan como dos filtros. El servicio fuerza orden estable independientemente del sort solicitado y conserva page/size; defaults HTTP 0/20.

ADMIN puede consultar auditoría de otros usuarios; no aplica aislamiento por propietario como un endpoint personal. Hay `@EntityGraph(usuario)` para cargar los datos requeridos por el DTO. Respuestas previstas: 200 página, 400 por menos de dos filtros/rango invertido/tipo inválido, 401 sin JWT y 403 sin ADMIN. Las pruebas cubren rechazo de USER, filtros insuficientes, fechas invertidas y orden determinista, pero no certifican integración HTTP ni predicados ejecutados en BD.

Ejemplo ilustrativo: `GET /api/audit-logs/advanced-search?action=CREATE_CASE&entityType=Expediente&page=0&size=20`.

### 4.2.4.4. Execution Evidence

Ver anexo de pruebas y lista final de capturas. Los resultados almacenados no prueban el código generativo incorporado el 29/11: existe `LegalRecordGenerationServiceTest.java` pero no se encontró reporte Surefire correspondiente. Ninguna evidencia autoriza afirmar respuesta Gemini real, esquema remoto vector(768), dominio saludable o persistencia del volumen.

### 4.2.4.5. Team Collaboration Insights

Ver conteos y cambios por identidad Git en el anexo. Hay múltiples nombres para posibles integrantes y merges de ramas nominales; no se unifican identidades sin validación. Los mensajes y diffs prueban cambios registrados bajo un autor Git, no distribución de horas, aprobación académica ni trabajo exclusivo de un sprint.

## Anexos comunes para 4.2.3 y 4.2.4

Los anexos siguientes se extraen del árbol auditado y de Git local. Se mantienen comunes para no duplicar evidencia ni atribuir artificialmente una HU a un sprint.

### A. Matriz de los 70 identificadores solicitados

Se enumeran 70 identificadores para hacer visible la cobertura y sus vacíos; **no se afirma haber recuperado 70 historias oficiales**. Los títulos identificados son descripciones respaldadas por la fuente indicada. “No identificable” significa que falta vincular el número académico a una operación. En todas las filas: Sprint pendiente y producción no verificada. Los códigos de éxito se complementan con las condiciones de error descritas en el documento; no son respuestas observadas.

| Identificador | Título descriptivo / oficial pendiente | Sprint | Método HTTP | Endpoint real | Controlador | Servicio | Repositorio | Parámetros | Rol requerido | HTTP esperado (éxito) | Estado de implementación | Evidencia de prueba existente | Observaciones |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| HU-001 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-002 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-003 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Documento local agrupa HU-003–006 en usuarios; correspondencia individual no confirmada; ver inventario funcional independiente |
| HU-004 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Documento local agrupa HU-003–006 en usuarios; correspondencia individual no confirmada; ver inventario funcional independiente |
| HU-005 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Documento local agrupa HU-003–006 en usuarios; correspondencia individual no confirmada; ver inventario funcional independiente |
| HU-006 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Documento local agrupa HU-003–006 en usuarios; correspondencia individual no confirmada; ver inventario funcional independiente |
| HU-007 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Documento local agrupa HU-007–011 en roles; correspondencia individual no confirmada para este ID; ver inventario funcional independiente |
| HU-008 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Documento local agrupa HU-007–011 en roles; correspondencia individual no confirmada para este ID; ver inventario funcional independiente |
| HU-009 | Consultar rol | P | GET | /api/roles/{id} | RolController | RolServiceImplement | IRolRepository | id | ADMIN | 200 | I; aceptación formal P | RolServiceImplTest | Comentario HU-009 en test; producción P |
| HU-010 | Actualizar rol | P | PUT | /api/roles/{id} | RolController | RolServiceImplement | IRolRepository | id; RolRequestDTO | ADMIN | 200 | I; aceptación formal P | RolServiceImplTest | Comentario HU-010 en test; producción P |
| HU-011 | Eliminar rol | P | DELETE | /api/roles/{id} | RolController | RolServiceImplement | IRolRepository | id | ADMIN | 204 | I; aceptación formal P | RolServiceImplTest | Comentario HU-011 en test; producción P |
| HU-012 | Registrar cliente | P | POST | /api/clients | ClienteController | ClienteServiceImplement | IClienteRepository | ClienteRequestDTO | Autenticado | 201 | I; aceptación formal P | ClienteControllerTest; ClienteServiceImplTest | Operation HU-012; producción P |
| HU-013 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-014 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-015 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-016 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-017 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-018 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-019 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-020 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-021 | Eliminar expediente | P | DELETE | /api/cases/{id} | ExpedienteController | ExpedienteServiceImplement | IExpedienteRepository | id | Propietario | 204 | I; aceptación formal P | ExpedienteServiceImplTest | Operation HU-021; 409 con dependencias; producción P |
| HU-022 | Cargar PDF a expediente | P | POST | /api/cases/{caseId}/documents/upload | ExpedienteController | DocumentoPreparationServiceImpl; DocumentoServiceImplement | IDocumentoRepository | caseId; multipart file/category | Propietario | 201 | I; aceptación formal P | DocumentoServiceImplTest; DocumentoPreparationServiceImplTest | Operation HU-022; intenta preparación; producción P |
| HU-023 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-024 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-025 | Actualizar metadatos de documento | P | PUT | /api/documents/{id} | DocumentoController | DocumentoServiceImplement | IDocumentoRepository | id; DocumentoUpdateRequestDTO | Propietario | 200 | I; aceptación formal P | DocumentoControllerTest; DocumentoServiceImplTest | Solo categoría; producción P |
| HU-026 | Eliminar documento | P | DELETE | /api/documents/{id} | DocumentoController | DocumentoServiceImplement | IDocumentoRepository | id | Propietario | 204 | I; aceptación formal P | DocumentoServiceImplTest | Operation HU-026; 409 si en uso; producción P |
| HU-027 | Descargar PDF original | P | GET | /api/documents/{documentId}/download | DocumentoController | DocumentoDownloadServiceImpl | IDocumentoRepository; IAuditLogRepository | documentId | Propietario | 200 PDF | I; aceptación formal P | DocumentoControllerTest; DocumentoDownloadServiceImplTest | Operation HU-027; producción P |
| HU-028 | Consultar texto extraído | P | GET | /api/documents/{documentId}/text | DocumentoController | DocumentoProcessingServiceImpl | IDocumentoRepository | documentId | Propietario | 200 | I; aceptación formal P | DocumentoControllerTest; DocumentoProcessingServiceImplTest | text puede ser null; producción P |
| HU-029 | Preparar documento para IA | P | POST | /api/documents/{documentId}/prepare | DocumentoController | DocumentoPreparationServiceImpl | IDocumentoRepository; IDocumentChunkRepository; ChunkEmbeddingRepository | documentId | Propietario | 200 | I; aceptación formal P | DocumentoPreparationServiceImplTest | Operation HU-029; producción P |
| HU-030 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-031 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-032 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-033 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-034 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-035 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-036 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-037 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-038 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-039 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-040 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-041 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-042 | Cantidad de documentos por cliente (rótulo técnico) | P | GET | /api/clients/document-count | ClienteController | ClienteServiceImplement | IClienteRepository.contarDocumentosPorCliente | Sin filtros | Propietario | 200 | I; aceptación formal P | Sin prueba específica identificada | HU-42 en repositorio y commit 0127672; no reasignar a HU-062; producción P |
| HU-043 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-044 | Consultar borrador | P | GET | /api/drafts/{id} | DraftsController | DraftsServiceImplement | IDraftsRepository | id | Creador y dueño de expediente | 200 | I; aceptación formal P | DraftsServiceImplTest (módulo) | Operation HU-044; producción P |
| HU-045 | Editar borrador | P | PUT | /api/drafts/{id} | DraftsController | DraftsServiceImplement | IDraftsRepository | id; DraftsRequestDTO | Creador y dueño de expediente | 200 | I; aceptación formal P | DraftsServiceImplTest | Operation HU-045; producción P |
| HU-046 | Eliminar borrador | P | DELETE | /api/drafts/{id} | DraftsController | DraftsServiceImplement | IDraftsRepository | id | Creador y dueño de expediente | 204 | I; aceptación formal P | DraftsServiceImplTest | Operation HU-046; producción P |
| HU-047 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-048 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-049 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-050 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-051 | Generación RAG y persistencia de fuentes | P | POST | /api/chat/sessions/{sessionId}/messages | ChatController | ChatServiceImpl; RAGServiceImpl; ChatStore; CitacionesIAServiceImplement | IMensajesRepository; ICitacionesIARepository; ChunkEmbeddingRepository | sessionId; ChatSendMessageRequestDTO | Dueño de sesión y expediente | 200 | I; aceptación formal P | CitacionesIAServiceImplTest; ChatAuditServiceTest; RAGAuditServiceTest (parciales) | Asociación documental; criterios pendientes; producción P |
| HU-052 | Consulta de fuentes de mensaje IA | P | GET | /api/chat/sessions/{sessionId}/messages/{messageId}/citations | CitacionesIAController | CitacionesIAServiceImplement | ICitacionesIARepository | sessionId; messageId | Dueño de sesión y expediente | 200 | I; aceptación formal P | CitacionesIAServiceImplTest | Asociación documental; mensaje ASSISTANT; producción P |
| HU-053 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-054 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-055 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-056 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-057 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-058 | Procesar PDF y extraer texto | P | POST | /api/documents/{documentId}/process | DocumentoController | DocumentoProcessingServiceImpl | IDocumentoRepository | documentId | Propietario | 200 | I; aceptación formal P | DocumentoProcessingServiceImplTest | Operation HU-058; producción P |
| HU-059 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-060 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | Sin título o vínculo individual verificable en fuentes examinadas; ver inventario funcional independiente |
| HU-061 | Cantidad de sesiones de chat por expediente | P | GET | /api/cases/chat-session-count | ExpedienteController | ExpedienteServiceImplement | IExpedienteRepository.contarSesionesPorExpediente | Sin filtros | Propietario | 200 | I; aceptación formal P | Sin prueba específica de JPQL identificada | HU-61 en repositorio; e717742; producción P |
| HU-062 | No identificable | P | P | P | P | P | P | P | P | P | P; no equivale a ausente | No atribuible sin vínculo HU | No reasignar document-count: fuente lo rotula HU-42; ver inventario funcional independiente |
| HU-063 | Casos abiertos con datos de abogado (histórico) | P | GET histórico | Ausente actual; histórico /api/cases/open-with-lawyer | Ausente para esta operación | Ausente para esta operación | Ver anexo histórico 0025221 | Ver anexo histórico | Ownership histórico | No certificable actual | H; no presente en HEAD | Sin prueba vigente específica identificada | No confundir commit con implementación actual; producción P |
| HU-064 | Borradores por expediente, estado y modificación | P | GET | /api/drafts/filter | DraftsController | DraftsServiceImplement | IDraftsRepository.consultarPorExpedienteEstadoYFecha | caseId/status/updatedFrom/updatedTo | Creador y dueño | 200 | I; aceptación formal P | DraftsServiceImplTest | HU-64 en consulta; filtros obligatorios en servicio; producción P |
| HU-065 | Resúmenes por expediente, tipo y creación | P | GET | /api/summaries/filter | SummariesController | SummariesServiceImplement | ISummariesRepository.consultarPorExpedienteTipoYFecha | caseId/summaryType/createdFrom/createdTo | Generador y dueño | 200 | I; aceptación formal P | SummariesServiceImplTest | HU-65 en consulta y commits; producción P |
| HU-066 | Expedientes por estado y apertura | P | GET | /api/cases | ExpedienteController | ExpedienteServiceImplement | IExpedienteRepository; ExpedienteSpecifications | status/openedFrom/openedTo opcionales | Propietario | 200 | I; aceptación formal P | ExpedienteControllerTest; ExpedienteServiceImplTest | HU-66 en Operation y commit; producción P |
| HU-067 | Documentos pendientes por abogado | P | GET | /api/documents/pending-review/{abogadoId} | DocumentoController | DocumentoServiceImplement | IDocumentoRepository | abogadoId; status opcional | Propio usuario o ADMIN | 200 | I; aceptación formal P | DocumentoControllerTest; DocumentoServiceImplTest | Pendiente de procesamiento; producción P |
| HU-068 | Expedientes de cliente por estado y apertura | P | GET | /api/clients/{clientId}/cases/filter | ClienteController | ExpedienteServiceImplement | IExpedienteRepository | clientId; status/openedFrom/openedTo obligatorios | Propietario | 200 | I; aceptación formal P | ClienteControllerTest; ExpedienteServiceImplTest | No confundir con ruta sin /filter; producción P |
| HU-069 | Sesiones por expediente y rango de actividad (histórico) | P | GET histórico | Ausente actual; histórico /api/chat/sessions/filter-by-case-and-date | Ausente para esta operación | Ausente para esta operación | Ver anexo histórico 0025221 | Ver anexo histórico | Ownership histórico | No certificable actual | H; no presente en HEAD | Sin prueba vigente específica identificada | No confundir commit con implementación actual; producción P |
| HU-070 | Auditoría con filtros combinados | P | GET | /api/audit-logs/advanced-search | AuditLogController | AuditLogServiceImpl | IAuditLogRepository; AuditLogSpecifications | Mínimo 2 de userId/action/entityType/from/to; page/size | ADMIN | 200 | I; aceptación formal P | AuditLogServiceImplTest | LocalDate; ruta base tiene otro contrato; producción P |

### B. Inventario completo de servicios HTTP actuales

Fuente: src/main/java/pe/edu/upc/legalai/controllers. Todas las rutas están pendientes de asignación a Sprint 3/4. HU P significa asociación académica pendiente, aunque la ruta sí exista. Los parámetros conservan anotaciones Java de path/query/multipart/default/validación. Response indica el tipo real; sus campos se detallan en el catálogo DTO.

HTTP común según código: 401 sin autenticación; 403 ante denegación; 400 por BadRequest/validación JSON/tipo; 404 por ResourceNotFound; 409 por conflicto/integridad; 413 tamaño multipart; 500 fallos internos/PDF/chunks; 503 IA/embeddings/RAG. No todos aplican a cada operación. El catch-all puede producir 500 en excepciones de binding sin handler propio. La tabla indica éxito explícito; consultar las condiciones específicas descritas en el cuerpo del informe.

| HU | Método HTTP | Endpoint | Acción / controlador | Parámetros | Request body | Response | HTTP éxito | Autenticación y autorización | Servicio invocado |
|---|---|---|---|---|---|---|---|---|---|
| P | GET | /api/audit-logs | AuditLogController.buscar | @RequestParam(required = false) Long userId, @RequestParam(required = false) String action, @RequestParam(required = false) String entityType, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to, @PageableDefault( sort = {"createdAt", "logId"}, direction = Sort.Direction.DESC ) Pageable pageable | Sin cuerpo | ResponseEntity&lt;Page&lt;AuditLogResponseDTO&gt;&gt; | 200 | JWT + ADMIN | auditLogService.buscar |
| HU-070 | GET | /api/audit-logs/advanced-search | AuditLogController.buscarConsultaAcademica | @RequestParam(required = false) Long userId, @RequestParam(required = false) String action, @RequestParam(required = false) String entityType, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @PageableDefault( page = 0, size = 20, sort = {"createdAt", "logId"}, direction = Sort.Direction.DESC ) Pageable pageable | Sin cuerpo | ResponseEntity&lt;Page&lt;AuditLogResponseDTO&gt;&gt; | 200 | JWT + ADMIN | auditLogService.buscarConsultaAcademica |
| P | GET | /api/audit-logs/{id} | AuditLogController.obtenerPorId | @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;AuditLogResponseDTO&gt; | 200 | JWT + ADMIN | auditLogService.obtenerPorId |
| P | GET | /api/audit-logs/usuario/{userId} | AuditLogController.listarPorUsuario | @PathVariable Long userId | Sin cuerpo | ResponseEntity&lt;List&lt;AuditLogResponseDTO&gt;&gt; | 200 | JWT + ADMIN | auditLogService.listarPorUsuario |
| P | POST | /api/auth/register | AuthController.register | @Valid @RequestBody AuthRegisterRequestDTO request | AuthRegisterRequestDTO | ResponseEntity&lt;AuthResponseDTO&gt; | 201 | Público | authService.register |
| P | POST | /api/auth/login | AuthController.login | @Valid @RequestBody AuthLoginRequestDTO request | AuthLoginRequestDTO | ResponseEntity&lt;AuthResponseDTO&gt; | 200 | Público | authService.login |
| P | POST | /api/chat/sessions | ChatController.crear | @Valid @RequestBody ChatCreateSessionRequestDTO request | ChatCreateSessionRequestDTO | ResponseEntity&lt;ChatSessionResponseDTO&gt; | 201 | JWT; ownership según servicio | chatService.crear |
| P | GET | /api/chat/sessions | ChatController.listar | @RequestParam(required = false) Long caseId, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size | Sin cuerpo | ResponseEntity&lt;List&lt;ChatSessionResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | chatService.listar |
| P | GET | /api/chat/sessions/{sessionId} | ChatController.obtener | @PathVariable Long sessionId | Sin cuerpo | ResponseEntity&lt;ChatSessionResponseDTO&gt; | 200 | JWT; ownership según servicio | chatService.obtener |
| HU-051 | POST | /api/chat/sessions/{sessionId}/messages | ChatController.enviar | @PathVariable Long sessionId, @Valid @RequestBody ChatSendMessageRequestDTO request | ChatSendMessageRequestDTO | ResponseEntity&lt;ChatMessageResponseDTO&gt; | 200 | JWT; ownership según servicio | chatService.enviarMensaje |
| P | GET | /api/chat/sessions/{sessionId}/messages | ChatController.historial | @PathVariable Long sessionId, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size | Sin cuerpo | ResponseEntity&lt;List&lt;ChatMessageDTO&gt;&gt; | 200 | JWT; ownership según servicio | chatService.historial |
| P | PATCH | /api/chat/sessions/{sessionId} | ChatController.actualizar | @PathVariable Long sessionId, @Valid @RequestBody ChatUpdateSessionRequestDTO request | ChatUpdateSessionRequestDTO | ResponseEntity&lt;ChatSessionResponseDTO&gt; | 200 | JWT; ownership según servicio | chatService.actualizarTitulo |
| P | DELETE | /api/chat/sessions/{sessionId} | ChatController.eliminar | @PathVariable Long sessionId | Sin cuerpo | ResponseEntity&lt;Void&gt; | 204 | JWT; ownership según servicio | chatService.eliminar |
| HU-052 | GET | /api/chat/sessions/{sessionId}/messages/{messageId}/citations | CitacionesIAController.listar | @Parameter(description = "Identificador positivo de la sesion propia") @PathVariable Long sessionId, @Parameter(description = "Identificador positivo del mensaje ASSISTANT") @PathVariable Long messageId | Sin cuerpo | List&lt;CitacionIAResponseDTO&gt; | 200 | JWT; ownership según servicio | citations.listarPorMensaje |
| HU-012 | POST | /api/clients | ClienteController.registrar | @Valid @RequestBody ClienteRequestDTO request | ClienteRequestDTO | ResponseEntity&lt;ClienteResponseDTO&gt; | 201 | JWT; ownership según servicio | clienteService.registrar |
| P | GET | /api/clients | ClienteController.listar | — | Sin cuerpo | ResponseEntity&lt;List&lt;ClienteResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | clienteService.listarPorUsuarioAutenticado |
| P | GET | /api/clients/{id} | ClienteController.buscarPorId | @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;ClienteResponseDTO&gt; | 200 | JWT; ownership según servicio | clienteService.buscarPorId |
| P | PUT | /api/clients/{id} | ClienteController.actualizar | @PathVariable Long id, @Valid @RequestBody ClienteRequestDTO request | ClienteRequestDTO | ResponseEntity&lt;ClienteResponseDTO&gt; | 200 | JWT; ownership según servicio | clienteService.actualizar |
| P | DELETE | /api/clients/{id} | ClienteController.eliminar | @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;Void&gt; | 204 | JWT; ownership según servicio | clienteService.eliminar |
| P | GET | /api/clients/{clientId}/cases | ClienteController.listarExpedientes | @PathVariable Long clientId | Sin cuerpo | ResponseEntity&lt;List&lt;ExpedienteResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | expedienteService.listarPorCliente |
| HU-068 | GET | /api/clients/{clientId}/cases/filter | ClienteController.filtrarExpedientes | @PathVariable Long clientId, @RequestParam EstadoExpediente status, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate openedFrom, @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate openedTo | Sin cuerpo | ResponseEntity&lt;List&lt;ExpedienteResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | expedienteService.filtrarPorClienteEstadoYFechaApertura |
| HU-042 | GET | /api/clients/document-count | ClienteController.listarCantidadDocumentos | — | Sin cuerpo | ResponseEntity&lt;List&lt;ClienteCantidadDocumentosResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | clienteService.listarCantidadDocumentosPorCliente |
| P | POST | /api/documents/{documentId}/chunks | DocumentChunkController.generar | @PathVariable Long documentId | Sin cuerpo | ChunkGenerationResponseDTO | 200 | JWT; ownership según servicio | service.generar |
| P | GET | /api/documents/{documentId}/chunks | DocumentChunkController.listar | @PathVariable Long documentId | Sin cuerpo | List&lt;DocumentChunkResponseDTO&gt; | 200 | JWT; ownership según servicio | service.listar |
| HU-029 | POST | /api/documents/{documentId}/prepare | DocumentoController.preparar | @Parameter(description = "ID del documento") @PathVariable Long documentId | Sin cuerpo | DocumentoPreparationResponseDTO | 200 | JWT; ownership según servicio | preparation.preparar |
| P | GET | /api/documents/{documentId}/preparation | DocumentoController.estadoPreparacion | @Parameter(description = "ID del documento") @PathVariable Long documentId | Sin cuerpo | DocumentoPreparationResponseDTO | 200 | JWT; ownership según servicio | preparation.estado |
| HU-027 | GET | /api/documents/{documentId}/download | DocumentoController.descargar | @Parameter(description = "ID del documento") @PathVariable Long documentId | Sin cuerpo | ResponseEntity&lt;Resource&gt; | 200 | JWT; ownership según servicio | downloads.descargar |
| HU-058 | POST | /api/documents/{documentId}/process | DocumentoController.procesar | @Parameter(description = "ID del documento") @PathVariable Long documentId | Sin cuerpo | ResponseEntity&lt;DocumentoResponseDTO&gt; | 200 | JWT; ownership según servicio | processingService.procesar |
| HU-028 | GET | /api/documents/{documentId}/text | DocumentoController.obtenerTexto | @Parameter(description = "ID del documento") @PathVariable Long documentId | Sin cuerpo | ResponseEntity&lt;DocumentoTextResponseDTO&gt; | 200 | JWT; ownership según servicio | processingService.obtenerTexto |
| HU-067 | GET | /api/documents/pending-review/{abogadoId} | DocumentoController.listarPendientesRevision | @Parameter(description = "ID del abogado") @PathVariable Long abogadoId, @Parameter(description = "Filtra por un estado pendiente: UPLOADED, PROCESSING o ERROR") @RequestParam(required = false) EstadoProcesamiento status | Sin cuerpo | ResponseEntity&lt;List&lt;DocumentoPendienteResponseDTO&gt;&gt; | 200 | JWT; propio usuario o ADMIN | documentoService.listarPendientesRevision |
| P | GET | /api/documents/{id} | DocumentoController.buscarPorId | @Parameter(description = "ID del documento") @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;DocumentoResponseDTO&gt; | 200 | JWT; ownership según servicio | documentoService.buscarPorId |
| HU-025 | PUT | /api/documents/{id} | DocumentoController.actualizar | @Parameter(description = "ID del documento") @PathVariable Long id, @Valid @RequestBody DocumentoUpdateRequestDTO request | DocumentoUpdateRequestDTO | ResponseEntity&lt;DocumentoResponseDTO&gt; | 200 | JWT; ownership según servicio | documentoService.actualizar |
| HU-026 | DELETE | /api/documents/{id} | DocumentoController.eliminar | @Parameter(description = "ID del documento") @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;Void&gt; | 204 | JWT; ownership según servicio | documentoService.eliminar |
| P | POST | /api/drafts | DraftsController.registrar | @Valid @RequestBody DraftsRequestDTO request | DraftsRequestDTO | ResponseEntity&lt;DraftsResponseDTO&gt; | 201 | JWT; ownership según servicio | generation.complete; draftsService.registrar |
| P | GET | /api/drafts | DraftsController.listar | — | Sin cuerpo | ResponseEntity&lt;List&lt;DraftsResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | draftsService.listarPorUsuarioAutenticado |
| HU-064 | GET | /api/drafts/filter | DraftsController.consultarPorExpedienteEstadoYFecha | @RequestParam(name = "caseId", required = false) Long caseId, @RequestParam(name = "status", required = false) String status, @RequestParam(name = "updatedFrom", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate updatedFrom, @RequestParam(name = "updatedTo", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate updatedTo | Sin cuerpo | ResponseEntity&lt;List&lt;DraftsConsultaResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | draftsService.consultarPorExpedienteEstadoYFecha |
| HU-044 | GET | /api/drafts/{id} | DraftsController.buscarPorId | @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;DraftsResponseDTO&gt; | 200 | JWT; ownership según servicio | draftsService.buscarPorId |
| HU-045 | PUT | /api/drafts/{id} | DraftsController.actualizar | @PathVariable Long id, @Validated({Default.class, RecordUpdate.class}) @RequestBody DraftsRequestDTO request | DraftsRequestDTO | ResponseEntity&lt;DraftsResponseDTO&gt; | 200 | JWT; ownership según servicio | draftsService.actualizar |
| HU-046 | DELETE | /api/drafts/{id} | DraftsController.eliminar | @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;Void&gt; | 204 | JWT; ownership según servicio | draftsService.eliminar |
| P | POST | /api/cases | ExpedienteController.registrar | @Valid @RequestBody ExpedienteRequestDTO request | ExpedienteRequestDTO | ResponseEntity&lt;ExpedienteResponseDTO&gt; | 201 | JWT; ownership según servicio | expedienteService.registrar |
| HU-066 | GET | /api/cases | ExpedienteController.listar | @RequestParam(required = false) EstadoExpediente status, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate openedFrom, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate openedTo | Sin cuerpo | ResponseEntity&lt;List&lt;ExpedienteResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | expedienteService.listarPorUsuarioAutenticado; expedienteService.listarPorEstadoYFecha |
| P | GET | /api/cases/{id} | ExpedienteController.buscarPorId | @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;ExpedienteResponseDTO&gt; | 200 | JWT; ownership según servicio | expedienteService.buscarPorId |
| P | PUT | /api/cases/{id} | ExpedienteController.actualizar | @PathVariable Long id, @Valid @RequestBody ExpedienteRequestDTO request | ExpedienteRequestDTO | ResponseEntity&lt;ExpedienteResponseDTO&gt; | 200 | JWT; ownership según servicio | expedienteService.actualizar |
| HU-021 | DELETE | /api/cases/{id} | ExpedienteController.eliminar | @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;Void&gt; | 204 | JWT; ownership según servicio | expedienteService.eliminar |
| P | POST | /api/cases/{caseId}/documents | ExpedienteController.registrarDocumento | @PathVariable Long caseId, @Valid @RequestBody DocumentoRequestDTO request | DocumentoRequestDTO | ResponseEntity&lt;DocumentoResponseDTO&gt; | 201 | JWT; ownership según servicio | documentoService.registrar |
| P | GET | /api/cases/{caseId}/documents | ExpedienteController.listarDocumentos | @PathVariable Long caseId | Sin cuerpo | ResponseEntity&lt;List&lt;DocumentoResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | documentoService.listarPorExpediente |
| HU-022 | POST | /api/cases/{caseId}/documents/upload | ExpedienteController.subirArchivo | @PathVariable Long caseId, @RequestPart("file") MultipartFile file, @RequestPart(value = "category", required = false) String category | multipart/form-data: file, category opcional | ResponseEntity&lt;DocumentoResponseDTO&gt; | 201 | JWT; ownership según servicio | preparation.subirYPreparar |
| HU-061 | GET | /api/cases/chat-session-count | ExpedienteController.listarCantidadSesiones | — | Sin cuerpo | ResponseEntity&lt;List&lt;ExpedienteCantidadSesionesResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | expedienteService.listarCantidadSesionesPorExpediente |
| P | GET | /api/roles | RolController.listar | — | Sin cuerpo | ResponseEntity&lt;List&lt;RolResponseDTO&gt;&gt; | 200 | JWT + ADMIN | rolService.listar |
| P | POST | /api/roles | RolController.registrar | @Valid @RequestBody RolRequestDTO request | RolRequestDTO | ResponseEntity&lt;RolResponseDTO&gt; | 201 | JWT + ADMIN | rolService.registrar |
| HU-009 | GET | /api/roles/{id} | RolController.buscarPorId | @Parameter(description = "Identificador positivo del rol") @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;RolResponseDTO&gt; | 200 | JWT + ADMIN | rolService.buscarPorId |
| HU-010 | PUT | /api/roles/{id} | RolController.actualizar | @Parameter(description = "Identificador positivo del rol") @PathVariable Long id, @Valid @RequestBody RolRequestDTO request | RolRequestDTO | ResponseEntity&lt;RolResponseDTO&gt; | 200 | JWT + ADMIN | rolService.actualizar |
| HU-011 | DELETE | /api/roles/{id} | RolController.eliminar | @Parameter(description = "Identificador positivo del rol") @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;Void&gt; | 204 | JWT + ADMIN | rolService.eliminar |
| P | POST | /api/documents/{documentId}/embeddings | SemanticSearchController.generate | @PathVariable Long documentId, @RequestParam(defaultValue = "false") boolean force | Sin cuerpo | EmbeddingGenerationResponseDTO | 200 | JWT; ownership según servicio | service.generar |
| HU-101 (fuera de 001–070) | POST | /api/documents/{documentId}/search | SemanticSearchController.searchDocument | @PathVariable Long documentId, @Valid @RequestBody SemanticSearchRequestDTO request | SemanticSearchRequestDTO | List&lt;SemanticSearchResultDTO&gt; | 200 | JWT; ownership según servicio | service.searchDocument |
| HU-101 (fuera de 001–070) | POST | /api/cases/{caseId}/search | SemanticSearchController.searchCase | @PathVariable Long caseId, @Valid @RequestBody SemanticSearchRequestDTO request | SemanticSearchRequestDTO | List&lt;SemanticSearchResultDTO&gt; | 200 | JWT; ownership según servicio | service.searchCase |
| P | POST | /api/summaries | SummariesController.registrar | @Valid @RequestBody SummariesRequestDTO request | SummariesRequestDTO | ResponseEntity&lt;SummariesResponseDTO&gt; | 201 | JWT; ownership según servicio | generation.complete; summariesService.registrar |
| P | GET | /api/summaries | SummariesController.listar | — | Sin cuerpo | ResponseEntity&lt;List&lt;SummariesResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | summariesService.listarPorUsuarioAutenticado |
| HU-065 | GET | /api/summaries/filter | SummariesController.consultarPorExpedienteTipoYFecha | @RequestParam(name = "caseId", required = false) Long caseId, @RequestParam(name = "summaryType", required = false) String summaryType, @RequestParam(name = "createdFrom", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdFrom, @RequestParam(name = "createdTo", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdTo | Sin cuerpo | ResponseEntity&lt;List&lt;SummariesConsultaResponseDTO&gt;&gt; | 200 | JWT; ownership según servicio | summariesService.consultarPorExpedienteTipoYFecha |
| P | GET | /api/summaries/{id} | SummariesController.buscarPorId | @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;SummariesResponseDTO&gt; | 200 | JWT; ownership según servicio | summariesService.buscarPorId |
| P | PUT | /api/summaries/{id} | SummariesController.actualizar | @PathVariable Long id, @Validated({Default.class, RecordUpdate.class}) @RequestBody SummariesRequestDTO request | SummariesRequestDTO | ResponseEntity&lt;SummariesResponseDTO&gt; | 200 | JWT; ownership según servicio | summariesService.actualizar |
| P | DELETE | /api/summaries/{id} | SummariesController.eliminar | @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;Void&gt; | 204 | JWT; ownership según servicio | summariesService.eliminar |
| P | GET | /api/users/me | UsuarioController.me | — | Sin cuerpo | ResponseEntity&lt;UsuarioResponseDTO&gt; | 200 | JWT; ownership según servicio | usuarioService.obtenerPerfilAutenticado |
| P | GET | /api/users | UsuarioController.listar | — | Sin cuerpo | ResponseEntity&lt;List&lt;UsuarioResponseDTO&gt;&gt; | 200 | JWT + ADMIN | usuarioService.listar |
| P | GET | /api/users/{id} | UsuarioController.buscarPorId | @Parameter(description = "Identificador positivo del usuario") @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;UsuarioResponseDTO&gt; | 200 | JWT + ADMIN | usuarioService.buscarPorId |
| P | PUT | /api/users/{id} | UsuarioController.actualizar | @Parameter(description = "Identificador positivo del usuario") @PathVariable Long id, @Valid @RequestBody UsuarioUpdateRequestDTO request | UsuarioUpdateRequestDTO | ResponseEntity&lt;UsuarioResponseDTO&gt; | 200 | JWT + ADMIN | usuarioService.actualizar |
| P | DELETE | /api/users/{id} | UsuarioController.eliminar | @Parameter(description = "Identificador positivo del usuario") @PathVariable Long id | Sin cuerpo | ResponseEntity&lt;Void&gt; | 204 | JWT + ADMIN | usuarioService.eliminar |

Total de mappings HTTP inventariados: 67. No existen controladores públicos IAController o RAGController en el árbol actual; no inventar rutas directas de esos servicios.

### C. Componentes y contratos DTO

Catálogo de archivos relativos a src/main/java/pe/edu/upc/legalai, incluidos servicios internos sin endpoint.

| Paquete | Clases/interfaces presentes |
|---|---|
| controllers | [AuditLogController](src/main/java/pe/edu/upc/legalai/controllers/AuditLogController.java), [AuthController](src/main/java/pe/edu/upc/legalai/controllers/AuthController.java), [ChatController](src/main/java/pe/edu/upc/legalai/controllers/ChatController.java), [CitacionesIAController](src/main/java/pe/edu/upc/legalai/controllers/CitacionesIAController.java), [ClienteController](src/main/java/pe/edu/upc/legalai/controllers/ClienteController.java), [DocumentChunkController](src/main/java/pe/edu/upc/legalai/controllers/DocumentChunkController.java), [DocumentoController](src/main/java/pe/edu/upc/legalai/controllers/DocumentoController.java), [DraftsController](src/main/java/pe/edu/upc/legalai/controllers/DraftsController.java), [ExpedienteController](src/main/java/pe/edu/upc/legalai/controllers/ExpedienteController.java), [RolController](src/main/java/pe/edu/upc/legalai/controllers/RolController.java), [SemanticSearchController](src/main/java/pe/edu/upc/legalai/controllers/SemanticSearchController.java), [SummariesController](src/main/java/pe/edu/upc/legalai/controllers/SummariesController.java), [UsuarioController](src/main/java/pe/edu/upc/legalai/controllers/UsuarioController.java) |
| servicesinterfaces | [AuditLogService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/AuditLogService.java), [AuthService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/AuthService.java), [ChatService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/ChatService.java), [DocumentChunkService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/DocumentChunkService.java), [DocumentoDownloadService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/DocumentoDownloadService.java), [DocumentoPreparationService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/DocumentoPreparationService.java), [DocumentoProcessingService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/DocumentoProcessingService.java), [EmbeddingService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/EmbeddingService.java), [IAService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/IAService.java), [ICitacionesIAService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/ICitacionesIAService.java), [IClienteService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/IClienteService.java), [IDocumentoService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/IDocumentoService.java), [IDraftsService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/IDraftsService.java), [IExpedienteService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/IExpedienteService.java), [IRolService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/IRolService.java), [ISesionChatService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/ISesionChatService.java), [ISummariesService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/ISummariesService.java), [IUsuarioService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/IUsuarioService.java), [RAGService](src/main/java/pe/edu/upc/legalai/servicesinterfaces/RAGService.java) |
| servicesimplements | [AuditLogServiceImpl](src/main/java/pe/edu/upc/legalai/servicesimplements/AuditLogServiceImpl.java), [AuthServiceImpl](src/main/java/pe/edu/upc/legalai/servicesimplements/AuthServiceImpl.java), [CharacterChunker](src/main/java/pe/edu/upc/legalai/servicesimplements/CharacterChunker.java), [ChatAuditService](src/main/java/pe/edu/upc/legalai/servicesimplements/ChatAuditService.java), [ChatQueryRewriter](src/main/java/pe/edu/upc/legalai/servicesimplements/ChatQueryRewriter.java), [ChatServiceImpl](src/main/java/pe/edu/upc/legalai/servicesimplements/ChatServiceImpl.java), [ChatStore](src/main/java/pe/edu/upc/legalai/servicesimplements/ChatStore.java), [CitacionesIAServiceImplement](src/main/java/pe/edu/upc/legalai/servicesimplements/CitacionesIAServiceImplement.java), [ClienteServiceImplement](src/main/java/pe/edu/upc/legalai/servicesimplements/ClienteServiceImplement.java), [DocumentChunkServiceImpl](src/main/java/pe/edu/upc/legalai/servicesimplements/DocumentChunkServiceImpl.java), [DocumentoDownloadServiceImpl](src/main/java/pe/edu/upc/legalai/servicesimplements/DocumentoDownloadServiceImpl.java), [DocumentoPreparationServiceImpl](src/main/java/pe/edu/upc/legalai/servicesimplements/DocumentoPreparationServiceImpl.java), [DocumentoProcessingServiceImpl](src/main/java/pe/edu/upc/legalai/servicesimplements/DocumentoProcessingServiceImpl.java), [DocumentoServiceImplement](src/main/java/pe/edu/upc/legalai/servicesimplements/DocumentoServiceImplement.java), [DocumentStorage](src/main/java/pe/edu/upc/legalai/servicesimplements/DocumentStorage.java), [DraftsServiceImplement](src/main/java/pe/edu/upc/legalai/servicesimplements/DraftsServiceImplement.java), [ExpedienteServiceImplement](src/main/java/pe/edu/upc/legalai/servicesimplements/ExpedienteServiceImplement.java), [GeminiEmbeddingServiceImpl](src/main/java/pe/edu/upc/legalai/servicesimplements/GeminiEmbeddingServiceImpl.java), [GeminiIAServiceImpl](src/main/java/pe/edu/upc/legalai/servicesimplements/GeminiIAServiceImpl.java), [LegalRecordGenerationService](src/main/java/pe/edu/upc/legalai/servicesimplements/LegalRecordGenerationService.java), [RAGAuditService](src/main/java/pe/edu/upc/legalai/servicesimplements/RAGAuditService.java), [RAGContextBuilder](src/main/java/pe/edu/upc/legalai/servicesimplements/RAGContextBuilder.java), [RAGServiceImpl](src/main/java/pe/edu/upc/legalai/servicesimplements/RAGServiceImpl.java), [RolServiceImplement](src/main/java/pe/edu/upc/legalai/servicesimplements/RolServiceImplement.java), [SemanticSearchService](src/main/java/pe/edu/upc/legalai/servicesimplements/SemanticSearchService.java), [SesionChatServiceImplement](src/main/java/pe/edu/upc/legalai/servicesimplements/SesionChatServiceImplement.java), [SummariesServiceImplement](src/main/java/pe/edu/upc/legalai/servicesimplements/SummariesServiceImplement.java), [UsuarioServiceImplement](src/main/java/pe/edu/upc/legalai/servicesimplements/UsuarioServiceImplement.java) |
| repositories | [AuditLogSpecifications](src/main/java/pe/edu/upc/legalai/repositories/AuditLogSpecifications.java), [ChunkEmbeddingRepository](src/main/java/pe/edu/upc/legalai/repositories/ChunkEmbeddingRepository.java), [ExpedienteSpecifications](src/main/java/pe/edu/upc/legalai/repositories/ExpedienteSpecifications.java), [IAuditLogRepository](src/main/java/pe/edu/upc/legalai/repositories/IAuditLogRepository.java), [ICitacionesIARepository](src/main/java/pe/edu/upc/legalai/repositories/ICitacionesIARepository.java), [IClienteRepository](src/main/java/pe/edu/upc/legalai/repositories/IClienteRepository.java), [IDocumentChunkRepository](src/main/java/pe/edu/upc/legalai/repositories/IDocumentChunkRepository.java), [IDocumentoRepository](src/main/java/pe/edu/upc/legalai/repositories/IDocumentoRepository.java), [IDraftsRepository](src/main/java/pe/edu/upc/legalai/repositories/IDraftsRepository.java), [IExpedienteRepository](src/main/java/pe/edu/upc/legalai/repositories/IExpedienteRepository.java), [IMensajesRepository](src/main/java/pe/edu/upc/legalai/repositories/IMensajesRepository.java), [IRolRepository](src/main/java/pe/edu/upc/legalai/repositories/IRolRepository.java), [ISesionChatRepository](src/main/java/pe/edu/upc/legalai/repositories/ISesionChatRepository.java), [ISummariesRepository](src/main/java/pe/edu/upc/legalai/repositories/ISummariesRepository.java), [IUsuarioRepository](src/main/java/pe/edu/upc/legalai/repositories/IUsuarioRepository.java) |
| entities | [AuditLog](src/main/java/pe/edu/upc/legalai/entities/AuditLog.java), [CitacionesIA](src/main/java/pe/edu/upc/legalai/entities/CitacionesIA.java), [Cliente](src/main/java/pe/edu/upc/legalai/entities/Cliente.java), [DocumentChunk](src/main/java/pe/edu/upc/legalai/entities/DocumentChunk.java), [Documento](src/main/java/pe/edu/upc/legalai/entities/Documento.java), [Drafts](src/main/java/pe/edu/upc/legalai/entities/Drafts.java), [EstadoExpediente](src/main/java/pe/edu/upc/legalai/entities/EstadoExpediente.java), [EstadoProcesamiento](src/main/java/pe/edu/upc/legalai/entities/EstadoProcesamiento.java), [Expediente](src/main/java/pe/edu/upc/legalai/entities/Expediente.java), [Mensajes](src/main/java/pe/edu/upc/legalai/entities/Mensajes.java), [Rol](src/main/java/pe/edu/upc/legalai/entities/Rol.java), [SenderType](src/main/java/pe/edu/upc/legalai/entities/SenderType.java), [SesionChat](src/main/java/pe/edu/upc/legalai/entities/SesionChat.java), [Summaries](src/main/java/pe/edu/upc/legalai/entities/Summaries.java), [TipoCliente](src/main/java/pe/edu/upc/legalai/entities/TipoCliente.java), [Usuario](src/main/java/pe/edu/upc/legalai/entities/Usuario.java) |
| configs | [ChatSettings](src/main/java/pe/edu/upc/legalai/configs/ChatSettings.java), [EmbeddingSettings](src/main/java/pe/edu/upc/legalai/configs/EmbeddingSettings.java), [GeminiConfig](src/main/java/pe/edu/upc/legalai/configs/GeminiConfig.java), [ModelMapperConfig](src/main/java/pe/edu/upc/legalai/configs/ModelMapperConfig.java), [RAGSettings](src/main/java/pe/edu/upc/legalai/configs/RAGSettings.java) |
| securities | [CorsConfig](src/main/java/pe/edu/upc/legalai/securities/CorsConfig.java), [JwtAuthenticationEntryPoint](src/main/java/pe/edu/upc/legalai/securities/JwtAuthenticationEntryPoint.java), [JwtRequestFilter](src/main/java/pe/edu/upc/legalai/securities/JwtRequestFilter.java), [JwtTokenUtil](src/main/java/pe/edu/upc/legalai/securities/JwtTokenUtil.java), [SwaggerConfig](src/main/java/pe/edu/upc/legalai/securities/SwaggerConfig.java), [UsuarioDetailsService](src/main/java/pe/edu/upc/legalai/securities/UsuarioDetailsService.java), [WebSecurityConfig](src/main/java/pe/edu/upc/legalai/securities/WebSecurityConfig.java) |
| exceptions | [BadRequestException](src/main/java/pe/edu/upc/legalai/exceptions/BadRequestException.java), [ChunkGenerationException](src/main/java/pe/edu/upc/legalai/exceptions/ChunkGenerationException.java), [DocumentProcessingException](src/main/java/pe/edu/upc/legalai/exceptions/DocumentProcessingException.java), [DocumentUploadException](src/main/java/pe/edu/upc/legalai/exceptions/DocumentUploadException.java), [DuplicateResourceException](src/main/java/pe/edu/upc/legalai/exceptions/DuplicateResourceException.java), [EmbeddingException](src/main/java/pe/edu/upc/legalai/exceptions/EmbeddingException.java), [ErrorResponse](src/main/java/pe/edu/upc/legalai/exceptions/ErrorResponse.java), [GlobalExceptionHandler](src/main/java/pe/edu/upc/legalai/exceptions/GlobalExceptionHandler.java), [IAServiceException](src/main/java/pe/edu/upc/legalai/exceptions/IAServiceException.java), [RAGException](src/main/java/pe/edu/upc/legalai/exceptions/RAGException.java), [ResourceNotFoundException](src/main/java/pe/edu/upc/legalai/exceptions/ResourceNotFoundException.java), [UnauthorizedException](src/main/java/pe/edu/upc/legalai/exceptions/UnauthorizedException.java) |

#### Contratos de entrada y salida

Campos/records extraídos del DTO. Los tipos record se conservan literalmente. Las anotaciones completas de validación están en el enlace; campos internos no implican por sí solos una propiedad JSON expuesta.

| DTO / fuente | Campos Java declarados o componentes record |
|---|---|
| [AuthLoginRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/AuthLoginRequestDTO.java) | email: String; password: String |
| [AuthRegisterRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/AuthRegisterRequestDTO.java) | fullName: String; email: String; password: String |
| [ChatCreateSessionRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/ChatCreateSessionRequestDTO.java) | caseId: Long; documentId: Long; title: String |
| [ChatHistoryTurnDTO](src/main/java/pe/edu/upc/legalai/dtos/request/ChatHistoryTurnDTO.java) | String role, String content |
| [ChatSendMessageRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/ChatSendMessageRequestDTO.java) | content: String; clientMessageId: String |
| [ChatUpdateSessionRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/ChatUpdateSessionRequestDTO.java) | title: String |
| [ClienteRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/ClienteRequestDTO.java) | clientType: TipoCliente; fullNameOrCompany: String; documentNumber: String; email: String; phone: String; address: String |
| [DocumentoRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/DocumentoRequestDTO.java) | fileName: String; fileType: String; storageUrl: String; category: String; sizeBytes: Long |
| [DocumentoUpdateRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/DocumentoUpdateRequestDTO.java) | category: String |
| [DraftsRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/DraftsRequestDTO.java) | caseId: Long; title: String; prompt: String; draftType: String; content: String; status: String |
| [ExpedienteRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/ExpedienteRequestDTO.java) | clientId: Long; title: String; description: String; status: EstadoExpediente; openedAt: LocalDate; closedAt: LocalDate |
| [IAContextRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/IAContextRequestDTO.java) | String systemInstruction, String context, String question, List&lt;ChatHistoryTurnDTO&gt; historial |
| [IARequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/IARequestDTO.java) | prompt: String |
| [RAGRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/RAGRequestDTO.java) | question: String; topK: Integer |
| [RecordUpdate](src/main/java/pe/edu/upc/legalai/dtos/request/RecordUpdate.java) | — |
| [RolRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/RolRequestDTO.java) | @NotBlank @Size(max = 50) @Pattern(regexp = "[A-Za-z][A-Za-z0-9_]*") @Schema(example = "REVIEWER") String name, @Size(max = 255) String description |
| [SemanticSearchRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/SemanticSearchRequestDTO.java) | query: String; topK: Integer |
| [SesionChatRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/SesionChatRequestDTO.java) | titulo: String |
| [SummariesRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/SummariesRequestDTO.java) | documentId: Long; caseId: Long; summaryType: String; content: String |
| [UsuarioUpdateRequestDTO](src/main/java/pe/edu/upc/legalai/dtos/request/UsuarioUpdateRequestDTO.java) | @NotBlank @Size(max = 150) String fullName, @NotBlank @Email @Size(max = 150) @Schema(description = "Correo actual; no se permite cambiar la identidad JWT") String email |
| [AuditLogResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/AuditLogResponseDTO.java) | Long logId, Long userId, String userFullName, String userEmail, String action, String entityType, Long entityId, String details, LocalDateTime createdAt |
| [AuthResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/AuthResponseDTO.java) | tokenType: String; accessToken: String; user: UsuarioResponseDTO |
| [ChatMessageDTO](src/main/java/pe/edu/upc/legalai/dtos/response/ChatMessageDTO.java) | @Schema(example = "101") Long messageId, @Schema(description = "USER o ASSISTANT. El cliente nunca lo envia", example = "USER") String role, String content, LocalDateTime createdAt, @Schema(description = "Null si no se conservaron metadatos de la respuesta") String provider, @Schema(description = "Null si no se conservaron metadatos de la respuesta") String model, @Schema(description = "Null si no se conservaron metadatos de la respuesta") Integer retrievedChunks, @Schema(description = "CONSULTED_FRAGMENTS; null si los metadatos no estan disponibles") String sourcesType, @Schema(description = "Fuentes consultadas, no citas verificadas por afirmacion; null si no hay metadatos") List&lt;RAGSourceDTO&gt; sources |
| [ChatMessageResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/ChatMessageResponseDTO.java) | @Schema(example = "12") Long sessionId, ChatMessageDTO userMessage, ChatMessageDTO assistantMessage, @Schema(description = "Proveedor que respondio") String provider, @Schema(description = "Modelo real que respondio, incluido el fallback") String model, @Schema(description = "Numero de fragmentos enviados al modelo; null si es una respuesta historica sin metadatos") Integer retrievedChunks, @Schema(description = "CONSULTED_FRAGMENTS: fragmentos consultados, sin verificacion de respaldo por afirmacion") String sourcesType, @Schema(description = "Fragmentos reales enviados al modelo; null si no se conservaron metadatos. No son citas verificadas por afirmacion") List&lt;RAGSourceDTO&gt; sources |
| [ChatSessionResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/ChatSessionResponseDTO.java) | @Schema(example = "12") Long sessionId, @Schema(example = "1") Long caseId, @Schema(description = "Documento que acota la sesion, o null si usa el expediente completo", example = "5") Long documentId, @Schema(description = "True si la sesion fue limitada a un documento; si documentId es null, el documento fue eliminado y no se amplia el alcance") boolean documentScopeRequired, String title, @Schema(description = "Numero de mensajes registrados en la sesion", example = "4") long messageCount, LocalDateTime createdAt, LocalDateTime updatedAt |
| [ChatTurnMetadata](src/main/java/pe/edu/upc/legalai/dtos/response/ChatTurnMetadata.java) | String provider, String model, Integer retrievedChunks, String sourcesType, List&lt;RAGSourceDTO&gt; sources |
| [ChunkGenerationResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/ChunkGenerationResponseDTO.java) | Long documentId, int chunksCreated, int chunkSize, int overlap |
| [CitacionIAResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/CitacionIAResponseDTO.java) | Long citationId, Long messageId, Long documentId, Long chunkId, Double relevanceScore |
| [ClienteCantidadDocumentosResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/ClienteCantidadDocumentosResponseDTO.java) | clientId: Long; nombreCliente: String; cantidadDocumentos: Long |
| [ClienteResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/ClienteResponseDTO.java) | clientId: Long; clientType: TipoCliente; fullNameOrCompany: String; documentNumber: String; email: String; phone: String; address: String; createdAt: LocalDateTime; updatedAt: LocalDateTime |
| [DocumentChunkResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/DocumentChunkResponseDTO.java) | Long chunkId, Long documentId, int chunkIndex, String content, int charStart, int charEnd |
| [DocumentoPendienteResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/DocumentoPendienteResponseDTO.java) | caseTitle: String |
| [DocumentoPreparationResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/DocumentoPreparationResponseDTO.java) | Long documentId, EstadoProcesamiento processingStatus, String stage, boolean readyForRag, long chunks, long embeddedChunks |
| [DocumentoResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/DocumentoResponseDTO.java) | documentId: Long; caseId: Long; fileName: String; fileType: String; storageUrl: String; category: String; sizeBytes: Long; processingStatus: EstadoProcesamiento; createdAt: LocalDateTime; updatedAt: LocalDateTime; extractedTextLength: int |
| [DocumentoTextResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/DocumentoTextResponseDTO.java) | Long documentId, EstadoProcesamiento processingStatus, String text, String message |
| [DraftsConsultaResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/DraftsConsultaResponseDTO.java) | draftId: Long; title: String; status: String; updatedAt: LocalDateTime |
| [DraftsResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/DraftsResponseDTO.java) | draftId: Long; caseId: Long; createdByUserId: Long; title: String; prompt: String; content: String; status: String; createdAt: LocalDateTime; updatedAt: LocalDateTime |
| [EmbeddingGenerationResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/EmbeddingGenerationResponseDTO.java) | Long documentId, int chunksProcessed, int embeddingsGenerated |
| [ExpedienteCantidadSesionesResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/ExpedienteCantidadSesionesResponseDTO.java) | caseId: Long; tituloExpediente: String; cantidadSesiones: Long |
| [ExpedienteResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/ExpedienteResponseDTO.java) | caseId: Long; clientId: Long; title: String; description: String; status: EstadoExpediente; openedAt: LocalDate; closedAt: LocalDate; createdAt: LocalDateTime; updatedAt: LocalDateTime |
| [IAResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/IAResponseDTO.java) | answer: String; provider: String; model: String |
| [RAGResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/RAGResponseDTO.java) | String answer, String provider, String model, @Schema(description = "Numero de fragmentos seleccionados y enviados al modelo") int retrievedChunks, @Schema(description = "CONSULTED_FRAGMENTS: fuentes consultadas, sin verificacion de respaldo por afirmacion") String sourcesType, List&lt;RAGSourceDTO&gt; sources |
| [RAGSourceDTO](src/main/java/pe/edu/upc/legalai/dtos/response/RAGSourceDTO.java) | String reference, Long documentId, String documentName, Long chunkId, int chunkIndex, String excerpt, double distance, Integer charStart, Integer charEnd |
| [RolResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/RolResponseDTO.java) | roleId: Long; name: String; description: String |
| [SemanticSearchResultDTO](src/main/java/pe/edu/upc/legalai/dtos/response/SemanticSearchResultDTO.java) | Long chunkId, Long documentId, int chunkIndex, String content, double distance, String documentName, Integer charStart, Integer charEnd |
| [SesionChatResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/SesionChatResponseDTO.java) | id: Long; expedienteId: Long; usuarioId: Long; titulo: String; createdAt: LocalDateTime; updatedAt: LocalDateTime |
| [SummariesConsultaResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/SummariesConsultaResponseDTO.java) | summaryId: Long; documentId: Long; summaryType: String; content: String; createdAt: LocalDateTime |
| [SummariesResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/SummariesResponseDTO.java) | summaryId: Long; documentId: Long; caseId: Long; generatedByUserId: Long; summaryType: String; content: String; createdAt: LocalDateTime |
| [UsuarioResponseDTO](src/main/java/pe/edu/upc/legalai/dtos/response/UsuarioResponseDTO.java) | userId: Long; roleId: Long; roleName: String; fullName: String; email: String; status: String; createdAt: LocalDateTime; updatedAt: LocalDateTime |

### D. Código exacto de consultas actuales

Extractos íntegros de los repositorios/Specifications relevantes al momento de la auditoría. Incluyen consultas derivadas (Spring Data construye el SQL; no hay SQL literal equivalente que pueda presentarse como ejecutado), JPQL y SQL nativo. HU-061: IExpedienteRepository; HU-064: IDraftsRepository; HU-065: ISummariesRepository; HU-066: ExpedienteSpecifications; HU-067: IDocumentoRepository; HU-068: método Between de IExpedienteRepository; HU-070: AuditLogSpecifications + IAuditLogRepository. IClienteRepository se conserva para evidenciar el rótulo HU-42, sin atribuirlo a HU-062.

#### IExpedienteRepository

Fuente: [IExpedienteRepository.java](src/main/java/pe/edu/upc/legalai/repositories/IExpedienteRepository.java).

```java
package pe.edu.upc.legalai.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import pe.edu.upc.legalai.dtos.response.ExpedienteCantidadSesionesResponseDTO;
import pe.edu.upc.legalai.entities.EstadoExpediente;
import pe.edu.upc.legalai.entities.Expediente;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface IExpedienteRepository extends JpaRepository<Expediente, Long>, JpaSpecificationExecutor<Expediente> {

    List<Expediente> findByOwnerUserId(Long userId);

    List<Expediente> findByClientClientIdAndOwnerUserId(Long clientId, Long userId);

    List<Expediente> findByClientClientIdAndOwnerUserIdAndStatusAndOpenedAtBetween(
            Long clientId, Long userId, EstadoExpediente status, LocalDate openedFrom, LocalDate openedTo);

    Optional<Expediente> findByCaseIdAndOwnerUserId(Long caseId, Long userId);
    // HU-61: titulo del expediente y cantidad de sesiones de chat asociadas
    @Query("""
            SELECT new pe.edu.upc.legalai.dtos.response.ExpedienteCantidadSesionesResponseDTO(
                       e.caseId, e.title, COUNT(s))
            FROM Expediente e
            LEFT JOIN SesionChat s ON s.expediente = e
            WHERE e.owner.userId = :userId
            GROUP BY e.caseId, e.title
            ORDER BY COUNT(s) DESC
            """)
    List<ExpedienteCantidadSesionesResponseDTO> contarSesionesPorExpediente(@Param("userId") Long userId);
}
```

#### IDraftsRepository

Fuente: [IDraftsRepository.java](src/main/java/pe/edu/upc/legalai/repositories/IDraftsRepository.java).

```java
package pe.edu.upc.legalai.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import pe.edu.upc.legalai.dtos.response.DraftsConsultaResponseDTO;
import pe.edu.upc.legalai.entities.Drafts;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface IDraftsRepository extends JpaRepository<Drafts, Long> {

    // HU-021: dependencias de un expediente antes de eliminarlo.
    long countByExpedienteCaseId(Long caseId);

    List<Drafts>
    findByCreatedByUserIdAndExpedienteOwnerUserIdOrderByDraftIdDesc(
            Long createdByUserId,
            Long ownerUserId
    );

    Optional<Drafts>
    findByDraftIdAndCreatedByUserIdAndExpedienteOwnerUserId(
            Long draftId,
            Long createdByUserId,
            Long ownerUserId
    );

    // HU-64: borradores por expediente, estado y fecha de modificación
    @Query("""
            SELECT new pe.edu.upc.legalai.dtos.response.DraftsConsultaResponseDTO(
                d.draftId,
                d.title,
                d.status,
                d.updatedAt
            )
            FROM Drafts d
            JOIN d.expediente e
            WHERE d.createdBy.userId = :userId
              AND e.owner.userId = :userId
              AND e.caseId = :caseId
              AND d.status = :status
              AND d.updatedAt >= :updatedFrom
              AND d.updatedAt < :updatedToExclusive
            ORDER BY d.updatedAt DESC, d.draftId DESC
            """)
    List<DraftsConsultaResponseDTO> consultarPorExpedienteEstadoYFecha(
            @Param("userId") Long userId,
            @Param("caseId") Long caseId,
            @Param("status") String status,
            @Param("updatedFrom") LocalDateTime updatedFrom,
            @Param("updatedToExclusive") LocalDateTime updatedToExclusive
    );
}
```

#### ISummariesRepository

Fuente: [ISummariesRepository.java](src/main/java/pe/edu/upc/legalai/repositories/ISummariesRepository.java).

```java
package pe.edu.upc.legalai.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import pe.edu.upc.legalai.dtos.response.SummariesConsultaResponseDTO;
import pe.edu.upc.legalai.entities.Summaries;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface ISummariesRepository
        extends JpaRepository<Summaries, Long> {

    // HU-021: dependencias de un expediente antes de eliminarlo.
    long countByExpedienteCaseId(Long caseId);


    List<Summaries> findByGeneratedByUserIdOrderBySummaryIdDesc(
            Long userId
    );

    Optional<Summaries> findBySummaryIdAndGeneratedByUserId(
            Long summaryId,
            Long userId
    );

    // HU-65: Resúmenes por expediente, tipo y fecha de creación
    @Query("""
            SELECT new pe.edu.upc.legalai.dtos.response.SummariesConsultaResponseDTO(
                s.summaryId,
                doc.documentId,
                s.summaryType,
                s.content,
                s.createdAt
            )
            FROM Summaries s
            LEFT JOIN s.expediente e
            LEFT JOIN s.documento doc
            LEFT JOIN doc.expediente de
            LEFT JOIN e.owner eo
            LEFT JOIN de.owner deo
            WHERE s.generatedBy.userId = :userId
              AND (e.caseId = :caseId OR de.caseId = :caseId)
              AND (e IS NULL OR eo.userId = :userId)
              AND (doc IS NULL OR deo.userId = :userId)
              AND (e IS NULL OR doc IS NULL OR e.caseId = de.caseId)
              AND s.summaryType = :summaryType
              AND s.createdAt >= :createdFrom
              AND s.createdAt < :createdToExclusive
            ORDER BY s.createdAt DESC, s.summaryId DESC
            """)
    List<SummariesConsultaResponseDTO> consultarPorExpedienteTipoYFecha(
            @Param("userId") Long userId,
            @Param("caseId") Long caseId,
            @Param("summaryType") String summaryType,
            @Param("createdFrom") LocalDateTime createdFrom,
            @Param("createdToExclusive") LocalDateTime createdToExclusive
    );
}
```

#### ExpedienteSpecifications

Fuente: [ExpedienteSpecifications.java](src/main/java/pe/edu/upc/legalai/repositories/ExpedienteSpecifications.java).

```java
package pe.edu.upc.legalai.repositories;

import org.springframework.data.jpa.domain.Specification;
import pe.edu.upc.legalai.entities.EstadoExpediente;
import pe.edu.upc.legalai.entities.Expediente;

import java.time.LocalDate;

public final class ExpedienteSpecifications {

    private ExpedienteSpecifications() {
    }

    public static Specification<Expediente> conFiltros(Long ownerUserId, EstadoExpediente status,
                                                        LocalDate openedFrom, LocalDate openedTo) {
        return (root, query, cb) -> {
            var predicates = cb.equal(root.get("owner").get("userId"), ownerUserId);
            if (status != null) {
                predicates = cb.and(predicates, cb.equal(root.get("status"), status));
            }
            if (openedFrom != null) {
                predicates = cb.and(predicates, cb.greaterThanOrEqualTo(root.get("openedAt"), openedFrom));
            }
            if (openedTo != null) {
                predicates = cb.and(predicates, cb.lessThanOrEqualTo(root.get("openedAt"), openedTo));
            }
            return predicates;
        };
    }
}
```

#### IDocumentoRepository

Fuente: [IDocumentoRepository.java](src/main/java/pe/edu/upc/legalai/repositories/IDocumentoRepository.java).

```java
package pe.edu.upc.legalai.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import pe.edu.upc.legalai.entities.Documento;
import pe.edu.upc.legalai.entities.EstadoProcesamiento;

import java.util.List;
import java.util.Optional;

@Repository
public interface IDocumentoRepository extends JpaRepository<Documento, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select d from Documento d where d.documentId = :id and d.expediente.owner.userId = :userId")
    Optional<Documento> findOwnedForProcessing(@org.springframework.data.repository.query.Param("id") Long id,
                                             @org.springframework.data.repository.query.Param("userId") Long userId);

    List<Documento> findByExpedienteCaseIdAndExpedienteOwnerUserId(Long caseId, Long userId);

    Optional<Documento> findByDocumentIdAndExpedienteOwnerUserId(Long documentId, Long userId);

    Optional<Documento> findByDocumentIdAndExpedienteCaseIdAndExpedienteOwnerUserId(Long documentId, Long caseId,
                                                                                     Long userId);

    // HU-021: dependencias de un expediente antes de eliminarlo.
    long countByExpedienteCaseId(Long caseId);

    List<Documento> findByExpedienteOwnerUserIdAndProcessingStatusInOrderByCreatedAtAsc(
            Long userId, List<EstadoProcesamiento> statuses);
}
```

#### AuditLogSpecifications

Fuente: [AuditLogSpecifications.java](src/main/java/pe/edu/upc/legalai/repositories/AuditLogSpecifications.java).

```java
package pe.edu.upc.legalai.repositories;

import org.springframework.data.jpa.domain.Specification;
import pe.edu.upc.legalai.entities.AuditLog;

import java.time.LocalDateTime;

public final class AuditLogSpecifications {

    private AuditLogSpecifications() {
    }

    public static Specification<AuditLog> conFiltros(Long userId, String action, String entityType,
                                                      LocalDateTime from, LocalDateTime to) {
        return (root, query, cb) -> {
            var predicates = cb.conjunction();
            if (userId != null) {
                predicates = cb.and(predicates, cb.equal(root.get("usuario").get("userId"), userId));
            }
            if (action != null && !action.isBlank()) {
                predicates = cb.and(predicates, cb.equal(cb.lower(root.get("action")), action.toLowerCase()));
            }
            if (entityType != null && !entityType.isBlank()) {
                predicates = cb.and(predicates, cb.equal(cb.lower(root.get("entityType")), entityType.toLowerCase()));
            }
            if (from != null) {
                predicates = cb.and(predicates, cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (to != null) {
                predicates = cb.and(predicates, cb.lessThanOrEqualTo(root.get("createdAt"), to));
            }
            return predicates;
        };
    }
}
```

#### IAuditLogRepository

Fuente: [IAuditLogRepository.java](src/main/java/pe/edu/upc/legalai/repositories/IAuditLogRepository.java).

```java
package pe.edu.upc.legalai.repositories;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import pe.edu.upc.legalai.entities.AuditLog;

import java.util.List;

@Repository
public interface IAuditLogRepository
        extends JpaRepository<AuditLog, Long>,
        JpaSpecificationExecutor<AuditLog> {

    // Carga el usuario en la misma consulta: el DTO expone su nombre y correo (evita N+1).
    @Override
    @EntityGraph(attributePaths = "usuario")
    Page<AuditLog> findAll(Specification<AuditLog> spec, Pageable pageable);

    @EntityGraph(attributePaths = "usuario")
    List<AuditLog> findByUsuarioUserIdOrderByCreatedAtDescLogIdDesc(Long userId);

    boolean existsByActionAndEntityTypeAndEntityIdAndUsuarioUserIdAndDetails(
            String action,
            String entityType,
            Long entityId,
            Long userId,
            String details
    );
}
```

#### IClienteRepository

Fuente: [IClienteRepository.java](src/main/java/pe/edu/upc/legalai/repositories/IClienteRepository.java).

```java
package pe.edu.upc.legalai.repositories;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import pe.edu.upc.legalai.dtos.response.ClienteCantidadDocumentosResponseDTO;
import pe.edu.upc.legalai.entities.Cliente;

import java.util.List;
import java.util.Optional;

@Repository
public interface IClienteRepository extends JpaRepository<Cliente, Long> {

    List<Cliente> findByOwnerUserId(Long userId);

    Optional<Cliente> findByClientIdAndOwnerUserId(Long clientId, Long userId);

    // HU-42: nombre del cliente y cantidad de documentos asociados
    @Query("""
            SELECT new pe.edu.upc.legalai.dtos.response.ClienteCantidadDocumentosResponseDTO(
                       c.clientId, c.fullNameOrCompany, COUNT(d))
            FROM Cliente c
            LEFT JOIN Expediente e ON e.client = c
            LEFT JOIN Documento d ON d.expediente = e
            WHERE c.owner.userId = :userId
            GROUP BY c.clientId, c.fullNameOrCompany
            ORDER BY COUNT(d) DESC
            """)
    List<ClienteCantidadDocumentosResponseDTO> contarDocumentosPorCliente(@Param("userId") Long userId);
}
```

#### ChunkEmbeddingRepository

Fuente: [ChunkEmbeddingRepository.java](src/main/java/pe/edu/upc/legalai/repositories/ChunkEmbeddingRepository.java).

```java
package pe.edu.upc.legalai.repositories;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pe.edu.upc.legalai.dtos.response.SemanticSearchResultDTO;
import pe.edu.upc.legalai.configs.EmbeddingSettings;
import pe.edu.upc.legalai.exceptions.EmbeddingException;
import java.util.List;
import java.util.Set;
import java.util.HashSet;

/**
 * Native vector access. JdbcTemplate participates in the existing JPA transaction.
 * This specialized JDBC/pgvector class intentionally remains outside the I*Repository
 * naming convention used for JPA interfaces.
 */
@Repository
public class ChunkEmbeddingRepository {
    private final JdbcTemplate jdbc;
    private final EmbeddingSettings settings;

    public ChunkEmbeddingRepository(JdbcTemplate jdbc, EmbeddingSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    public void validateSchema() {
        var types = jdbc.queryForList("""
                SELECT format_type(a.atttypid, a.atttypmod)
                FROM pg_attribute a
                WHERE a.attrelid = to_regclass('document_chunks')
                  AND a.attname = 'embedding' AND NOT a.attisdropped
                """, String.class);
        if (types.size() != 1 || !types.getFirst().equals("vector(" + settings.dimension() + ")"))
            throw new EmbeddingException("Ejecute la migracion pgvector; la columna embedding debe ser vector("
                    + settings.dimension() + ")");
    }

    public Set<Long> validChunkIds(Long documentId) {
        return new HashSet<>(jdbc.queryForList("""
                SELECT chunk_id FROM document_chunks
                WHERE document_id = ? AND embedding IS NOT NULL AND embedding_model = ?
                  AND vector_dims(embedding) = ? AND vector_norm(embedding) > 0
                """, Long.class, documentId, settings.model(), settings.dimension()));
    }

    public long countValidChunks(Long documentId) {
        return java.util.Objects.requireNonNull(jdbc.queryForObject("""
                SELECT count(*) FROM document_chunks
                WHERE document_id = ? AND embedding IS NOT NULL AND embedding_model = ?
                  AND vector_dims(embedding) = ? AND vector_norm(embedding) > 0
                """, Long.class, documentId, settings.model(), settings.dimension()));
    }

    public void save(Long documentId, Long chunkId, float[] vector) {
        int updated = jdbc.update("""
                UPDATE document_chunks SET embedding = CAST(? AS vector), embedding_model = ?
                WHERE document_id = ? AND chunk_id = ?
                """, settings.vectorLiteral(vector), settings.model(), documentId, chunkId);
        if (updated != 1) throw new EmbeddingException("El chunk " + chunkId + " ya no existe");
    }

    public List<SemanticSearchResultDTO> searchDocument(Long documentId, Long userId, float[] query, int topK) {
        return search(false, documentId, userId, query, topK);
    }

    public List<SemanticSearchResultDTO> searchCase(Long caseId, Long userId, float[] query, int topK) {
        return search(true, caseId, userId, query, topK);
    }

    private List<SemanticSearchResultDTO> search(boolean byCase, Long id, Long userId, float[] query, int topK) {
        // Only the fixed scope column is assembled; all external values remain bound parameters.
        String scope = byCase ? "d.case_id" : "d.document_id";
        String sql = """
                SELECT c.chunk_id, c.document_id, c.chunk_index, c.content, d.file_name, c.char_start, c.char_end,
                       c.embedding <=> CAST(? AS vector) AS distance
                FROM document_chunks c
                JOIN documents d ON d.document_id = c.document_id
                JOIN cases e ON e.case_id = d.case_id
                WHERE %s = ? AND e.owner_user_id = ?
                  AND c.embedding IS NOT NULL AND c.embedding_model = ?
                  AND vector_dims(c.embedding) = ? AND vector_norm(c.embedding) > 0
                ORDER BY distance ASC, c.chunk_id ASC LIMIT ?
                """.formatted(scope);
        return jdbc.query(sql, (rs, row) -> new SemanticSearchResultDTO(rs.getLong("chunk_id"),
                rs.getLong("document_id"), rs.getInt("chunk_index"), rs.getString("content"),
                rs.getDouble("distance"), rs.getString("file_name"), rs.getInt("char_start"), rs.getInt("char_end")), settings.vectorLiteral(query), id, userId,
                settings.model(), settings.dimension(), topK);
    }
}
```

#### HU-063 y HU-069: contratos exclusivamente históricos

Fuente: commit 0025221 en Git local. Los siguientes métodos NO existen en los repositorios actuales. El diff histórico añade las rutas descritas en 4.2.4; la ausencia actual se determinó leyendo los controladores y repositorios de HEAD. No se certifica runtime histórico.

```java
/* HU-063, IExpedienteRepository histórico: */
List<Expediente> findByOwnerUserIdAndStatusOrderByUpdatedAtDesc(Long userId, EstadoExpediente status);
/* HU-069, ISesionChatRepository histórico: */
List<SesionChat> findByUsuario_UserIdAndExpediente_CaseIdAndUpdatedAtBetweenOrderByUpdatedAtDesc(
        Long userId, Long caseId, java.time.LocalDateTime from, java.time.LocalDateTime to);
```

Fuente histórica: 0025221:dtos/response/ExpedienteAbiertoConAbogadoResponseDTO.java

```java
package pe.edu.upc.legalai.dtos.response;

import io.swagger.v3.oas.annotations.media.Schema;
import pe.edu.upc.legalai.entities.EstadoExpediente;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Schema(description = "Expediente abierto del usuario con datos del abogado propietario")
public class ExpedienteAbiertoConAbogadoResponseDTO {

    private Long caseId;
    private String title;
    private String description;
    private EstadoExpediente status;
    private LocalDate openedAt;
    private LocalDateTime updatedAt;
    private UsuarioResponseDTO abogado;

    public ExpedienteAbiertoConAbogadoResponseDTO(Long caseId, String title, String description,
                                                 EstadoExpediente status, LocalDate openedAt,
                                                 LocalDateTime updatedAt, UsuarioResponseDTO abogado) {
        this.caseId = caseId;
        this.title = title;
        this.description = description;
        this.status = status;
        this.openedAt = openedAt;
        this.updatedAt = updatedAt;
        this.abogado = abogado;
    }

    public Long getCaseId() {
        return caseId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public EstadoExpediente getStatus() {
        return status;
    }

    public LocalDate getOpenedAt() {
        return openedAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public UsuarioResponseDTO getAbogado() {
        return abogado;
    }
}
```

Fuente histórica: 0025221:servicesimplements/ExpedienteServiceImplement.java

```java
public List<ExpedienteAbiertoConAbogadoResponseDTO> listarCasosAbiertosConAbogado() {
        Usuario usuario = usuarioService.obtenerUsuarioAutenticado();
        return expedienteRepository.findByOwnerUserIdAndStatusOrderByUpdatedAtDesc(usuario.getUserId(), EstadoExpediente.OPEN)
                .stream()
                .map(this::toOpenWithLawyerResponse)
                .toList();
    }
```

Fuente histórica: 0025221:servicesimplements/ChatServiceImpl.java

```java
public List<ChatSessionResponseDTO> filtrarPorExpedienteYRangoActividad(Long caseId, LocalDateTime from, LocalDateTime to) {
        Usuario usuario = usuarios.obtenerUsuarioAutenticado();
        if (caseId == null || caseId <= 0) {
            throw new BadRequestException("caseId es obligatorio y debe ser un identificador valido");
        }
        if (from == null || to == null) {
            throw new BadRequestException("from y to son obligatorios");
        }
        if (from.isAfter(to)) {
            throw new BadRequestException("from no puede ser posterior a to");
        }
        buscarExpedientePropio(caseId, usuario.getUserId());
        List<SesionChat> sesionesFiltradas = sesiones.findByUsuario_UserIdAndExpediente_CaseIdAndUpdatedAtBetweenOrderByUpdatedAtDesc(
                usuario.getUserId(), caseId, from, to);
        return sesionesFiltradas.stream()
                .map(sesion -> toResponse(sesion, mensajes.countBySesionId(sesion.getId())))
                .toList();
    }
```

### E. Development Evidence for Sprint Review — historial Git

Selección por contenido técnico relevante a esta auditoría, **pendiente de clasificación a Sprint 3 o Sprint 4**. Repository es el origin local; Branch significa referencias locales que actualmente contienen el commit, no la rama original de autoría ni la rama desplegada. Committed on usa fecha de committer ISO 8601 (%cI), no fecha de autor. Un cuerpo vacío se indica explícitamente. Los archivos son del commit mediante diff-tree (primer padre para merges), no una atribución adicional al autor del merge.

| Repository | Branch (contención actual) | Commit ID | Commit Message | Commit Message Body | Committed on (Date) | Autor Git | Archivos relevantes | Sprint |
|---|---|---|---|---|---|---|---|---|
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | main, origin, origin/main | cdb69ca323ec628eb46bd590a83467ed9c05b0d6 | Merge pull request #64 from SlayerBlank/Mario-Giraldo | Implementa generacion de drafts y summaries con IA | 2026-11-29T16:51:01-05:00 | Giraldo Baldeon Mario | — | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | main, origin, origin/Mario-Giraldo, origin/main | 8e38f223d09a6afddcd99ad081bbb5d80c3a3101 | Implementa generación de borradores y resúmenes con IA | (vacío) | 2026-11-29T16:49:52-05:00 | GiraldoMario | src/main/java/pe/edu/upc/legalai/controllers/DraftsController.java, src/main/java/pe/edu/upc/legalai/controllers/SummariesController.java, src/main/java/pe/edu/upc/legalai/dtos/request/DraftsRequestDTO.java, src/main/java/pe/edu/upc/legalai/dtos/request/RecordUpdate.java, src/main/java/pe/edu/upc/legalai/dtos/request/SummariesRequestDTO.java, src/main/java/pe/edu/upc/legalai/servicesimplements/LegalRecordGenerationService.java, src/test/java/pe/edu/upc/legalai/LegalRecordGenerationServiceTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | main, origin, origin/Mario-Giraldo, origin/main | e50667d60aca1dc0f4647da764298d545367eefc | Prepare CORS para Railway-Render | (vacío) | 2026-11-27T12:08:53-05:00 | S3V3π | README.md, src/main/java/pe/edu/upc/legalai/securities/CorsConfig.java, src/main/java/pe/edu/upc/legalai/securities/JwtRequestFilter.java, src/main/java/pe/edu/upc/legalai/securities/WebSecurityConfig.java, src/test/java/pe/edu/upc/legalai/CorsSecurityTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | main, origin, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/main | 982ec8814bd48fa20ddfff272cbc7234e4180428 | chore: ignorar archivos .env para no subir claves (GEMINI_API_KEY) | El proyecto usa spring-dotenv, que carga .env automaticamente. Si alguien<br>guarda ahi su clave de Gemini, no debe llegar al repositorio. | 2026-11-26T16:46:36-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | .gitignore | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/main | 14dd6fe3077de4de74b94148a34cd6e9539adbe3 | fix: corregir HU de Sprint 1 y 2 de Jheanpiere segun revision de CA y TA | - HU-025: nuevo PUT /api/documents/{id} (DocumentoUpdateRequestDTO) para<br>  actualizar la categoria con ownership, validacion y auditoria.<br>- HU-028: /text devuelve processingStatus y un mensaje cuando el documento<br>  aun no tiene texto (sigue respondiendo 200).<br>- HU-67: DocumentoPendienteResponseDTO incluye el titulo del expediente y<br>  el filtro status solo acepta UPLOADED, PROCESSING o ERROR (400 si no).<br>- HU-021: no elimina expedientes con documentos, borradores, sesiones o<br>  resumenes; responde 409 con el detalle de lo asociado.<br>- HU-022: el PDF se guarda mediante DocumentStorage.store.<br>- HU-029: si fallan los fragmentos o embeddings, el documento queda en ERROR.<br>- HU-058: un documento en PROCESSING por mas de 10 minutos se puede reintentar.<br>- Swagger: @Tag, @Operation y @ApiResponse en Cliente, Expediente,<br>  Documento y Drafts controllers.<br>- Pruebas: roles, validacion de clientes, eliminacion de expedientes,<br>  carga, descarga, texto, procesamiento, preparacion y borradores ajenos<br>  (116 -&gt; 172 pruebas). | 2026-11-26T15:43:50-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/main/java/pe/edu/upc/legalai/controllers/ClienteController.java, src/main/java/pe/edu/upc/legalai/controllers/DocumentoController.java, src/main/java/pe/edu/upc/legalai/controllers/DraftsController.java, src/main/java/pe/edu/upc/legalai/controllers/ExpedienteController.java, src/main/java/pe/edu/upc/legalai/dtos/request/DocumentoUpdateRequestDTO.java, src/main/java/pe/edu/upc/legalai/dtos/response/DocumentoPendienteResponseDTO.java, src/main/java/pe/edu/upc/legalai/dtos/response/DocumentoTextResponseDTO.java, src/main/java/pe/edu/upc/legalai/repositories/IDocumentoRepository.java, src/main/java/pe/edu/upc/legalai/repositories/IDraftsRepository.java, src/main/java/pe/edu/upc/legalai/repositories/ISesionChatRepository.java; y 17 archivos más (ver diff del commit) | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 5f4b1236436d3c94ad1319a3fb99d877e4b6f966 | feat(hu-101): publicar endpoints de búsqueda semántica | Expone SemanticSearchService mediante POST /api/documents/{documentId}/search y POST /api/cases/{caseId}/search (query + topK 1-20), con validación, documentación Swagger y pruebas del controlador. | 2026-11-25T23:38:17-05:00 | JoshGasco | src/main/java/pe/edu/upc/legalai/controllers/SemanticSearchController.java, src/test/java/pe/edu/upc/legalai/SemanticSearchControllerTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 67c9dd939bc03875d83143cebcc8a8c1d527a6b2 | fix: seguridad y limpieza en documentos y auditoria | - pending-review: solo el propio abogado o un ADMIN puede consultar los<br>  documentos pendientes; para terceros responde 404 (antes cualquier<br>  usuario autenticado veia los documentos de otro cambiando el id).<br>- Eliminar documento borra tambien el PDF del storage tras el commit,<br>  solo si la carga multipart es verificable (un storageUrl registrado<br>  por metadatos no puede provocar el borrado de archivos ajenos).<br>- AuditLogResponseDTO incluye userFullName y userEmail; el usuario se<br>  carga con EntityGraph para evitar consultas N+1.<br>- show-sql desactivado por defecto (JPA_SHOW_SQL) y ddl-auto<br>  configurable (JPA_DDL_AUTO, por defecto update).<br>- Pruebas nuevas para los casos anteriores. | 2026-11-18T10:57:33-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/main/java/pe/edu/upc/legalai/dtos/response/AuditLogResponseDTO.java, src/main/java/pe/edu/upc/legalai/repositories/IAuditLogRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/AuditLogServiceImpl.java, src/main/java/pe/edu/upc/legalai/servicesimplements/DocumentoServiceImplement.java, src/main/resources/application.properties, src/test/java/pe/edu/upc/legalai/AuditLogServiceImplTest.java, src/test/java/pe/edu/upc/legalai/DocumentoServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 9ddbeaacf47540cb989f4a3772fa5d073b221139 | Ultimis | (vacío) | 2026-10-27T12:22:14-05:00 | S3V3π | database/migrations/20261027_drop_legacy_users_active.sql, docs/MIGRACION_USERS_ACTIVE.md | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 5105c900a4accfcff8add720596ff5bd40335947 | feat: completar usuarios roles y citaciones IA | (vacío) | 2026-10-23T09:42:09-05:00 | S3V3π | docs/USUARIOS_ROLES_CITACIONES_IA.md, src/main/java/pe/edu/upc/legalai/controllers/CitacionesIAController.java, src/main/java/pe/edu/upc/legalai/controllers/RolController.java, src/main/java/pe/edu/upc/legalai/controllers/UsuarioController.java, src/main/java/pe/edu/upc/legalai/dtos/request/RolRequestDTO.java, src/main/java/pe/edu/upc/legalai/dtos/request/UsuarioUpdateRequestDTO.java, src/main/java/pe/edu/upc/legalai/repositories/IRolRepository.java, src/main/java/pe/edu/upc/legalai/repositories/IUsuarioRepository.java, src/main/java/pe/edu/upc/legalai/securities/WebSecurityConfig.java, src/main/java/pe/edu/upc/legalai/servicesimplements/CitacionesIAServiceImplement.java; y 6 archivos más (ver diff del commit) | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 22a33493f81e080d7d0b289069c8a8f67d1542fc | HU-65-Consultar resúmenes por expediente, tipo y fecha de creación | HU-65-Consultar resúmenes por expediente, tipo y fecha de creación | 2026-10-05T05:13:01-05:00 | Giraldo Baldeon Mario | — | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | a1072c6276cfa53bbb87affb5a00a88b7425ad37 | HU-65-Consultar resúmenes por expediente, tipo y fecha de creación | (vacío) | 2026-10-05T05:10:47-05:00 | GiraldoMario | src/main/java/pe/edu/upc/legalai/controllers/SummariesController.java, src/main/java/pe/edu/upc/legalai/dtos/response/SummariesConsultaResponseDTO.java, src/main/java/pe/edu/upc/legalai/repositories/ISummariesRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/SummariesServiceImplement.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/ISummariesService.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | a880719b9bfdc76bdd026abc62910ce1486d282e | HU-64-Consultar borradores de un expediente por estado y fecha de modificación | HU-64-Consultar borradores de un expediente por estado y fecha de modificación | 2026-10-05T04:48:39-05:00 | Giraldo Baldeon Mario | — | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | d63d62da9f8b7e20c374285ca12f6d3f530f13e1 | HU-64-Consultar borradores de un expediente por estado y fecha de modificación | (vacío) | 2026-10-05T04:45:45-05:00 | GiraldoMario | src/main/java/pe/edu/upc/legalai/controllers/DraftsController.java, src/main/java/pe/edu/upc/legalai/dtos/response/DraftsConsultaResponseDTO.java, src/main/java/pe/edu/upc/legalai/repositories/IDraftsRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/DraftsServiceImplement.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/IDraftsService.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | a79fed90fbcb82263e84c80ac986074bd2b8d2a9 | Agregar pruebas unitarias de CitacionesIAServiceImplement | Cubre registrar(): mensaje que no es del asistente, sesion de otro<br>usuario, fuentes nulas o invalidas (documentId/chunkId/distance),<br>documento de la fuente no disponible, documento de otro expediente,<br>sesion acotada a un documento distinto, chunk inexistente o de otro<br>documento, y el camino exitoso con deduplicacion de chunks y calculo<br>de relevanceScore = 1 - distance. Cubre listarPorMensaje(): mensaje<br>inexistente y listado mapeado correctamente. | 2026-10-05T01:13:59-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/CitacionesIAServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 6803b87bd7293ffc225588cfb18b5f846c6fdea5 | Agregar pruebas unitarias de SummariesServiceImplement | Cubre registrar (sin documentId ni caseId, documento/expediente ajeno,<br>documento que no pertenece al expediente indicado, y los caminos<br>exitosos solo-caseId y solo-documentId), listarPorUsuarioAutenticado<br>(filtra resumenes sin relaciones propias), buscarPorId (id invalido,<br>inexistente y relacion con dueno distinto), actualizar y eliminar. | 2026-10-05T01:11:05-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/SummariesServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 01231ea0b5da35bbaa5bb7d02f60edbf265ec2d1 | Agregar pruebas unitarias de ChatAuditService | Cubre registrar() y registrarFallo(), verificando que ambos delegan<br>en AuditLogService con entityType ChatSession. | 2026-10-05T01:09:07-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/ChatAuditServiceTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 6d68177e1192e96ad347f61b6198cfd22cb2fe67 | Agregar pruebas unitarias de RAGAuditService | Cubre registrar() verificando el formato de los detalles de auditoria<br>para una consulta RAG exitosa (result=SUCCESS) y una fallida<br>(result=FAILED). | 2026-10-05T01:07:19-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/RAGAuditServiceTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 6d73b373428077d2018cfa4a70ea367ddad0aea6 | Agregar pruebas unitarias de DraftsServiceImplement | Cubre registrar (expediente propio y expediente ajeno -&gt; 404),<br>listarPorUsuarioAutenticado, buscarPorId (id invalido -&gt; 400 e<br>inexistente -&gt; 404), actualizar y eliminar, verificando el registro<br>de auditoria en cada operacion de escritura. | 2026-10-05T00:20:11-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/DraftsServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 44f31d49ad064e56a0a972f4694026a91a068b81 | Agregar pruebas unitarias de AuditLogServiceImpl | Cubre registrar(), buscar() (sin rol ADMIN, rango de fechas invertido<br>y paginacion/orden conservados), buscarConsultaAcademica() HU-070<br>(sin rol ADMIN, menos de dos filtros, fechas invertidas y orden<br>deterministico), obtenerPorId() (sin rol ADMIN, no encontrado y<br>encontrado) y listarPorUsuario() (sin rol ADMIN y orden conservado). | 2026-10-05T00:16:20-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/AuditLogServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | b488179ca298744f9c4f935e6b47127cfd89990c | Agregar pruebas unitarias de DocumentChunkServiceImpl | Cubre generar(): documento inexistente, no PROCESSED, sin texto<br>extraido, fragmentos vacios, camino exitoso (borra chunks previos<br>antes de guardar los nuevos y audita) y fallo de repositorio envuelto<br>en ChunkGenerationException. Cubre listar(): documento ajeno y<br>listado ordenado por indice. | 2026-10-05T00:07:21-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/DocumentChunkServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 9b5fa1ac55bfa69eadd0c9cf7b142354a4296e36 | Agregar pruebas unitarias de SesionChatServiceImplement | Cubre registrar, listarPorExpediente, listarPorUsuarioAutenticado,<br>buscarPorId, actualizar (titulo en blanco usa el valor por defecto;<br>titulo valido se recorta) y eliminar, verificando la delegacion<br>correcta hacia ChatService. | 2026-10-05T00:03:05-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/SesionChatServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | a67c594d8bdb561265fe66111b0d2b9599ff1101 | Agregar pruebas unitarias de UsuarioServiceImplement | Cubre obtenerUsuarioAutenticado: sin Authentication en el contexto,<br>no autenticado, token anonimo, usuario inexistente en BD, usuario<br>inactivo y el camino exitoso; y obtenerPerfilAutenticado mapeando al<br>DTO. | 2026-10-04T23:58:45-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/UsuarioServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 9b8cf1af6febd3efdd835bb6a987f6399bdf8b5c | Agregar pruebas unitarias de AuthServiceImpl | Cubre register (email duplicado, contrasena &gt; 72 bytes UTF-8, registro<br>exitoso con normalizacion de email) y login (credenciales invalidas y<br>login exitoso con registro de auditoria). | 2026-10-04T23:50:18-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/AuthServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 8c08cb5c56d9ac342d794da3069a574658b8f884 | Agregar pruebas unitarias de ClienteServiceImplement | Cubre registrar, buscarPorId (404), actualizar y eliminar, incluyendo<br>el registro de auditoria en cada operacion de escritura. | 2026-10-04T23:50:10-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/ClienteServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | eaaff316730b32389fde430b9a6f08a3f34e133c | Agregar pruebas unitarias de RolServiceImplement | Cubre listar() con roles existentes y con repositorio vacio. | 2026-10-04T23:50:05-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/test/java/pe/edu/upc/legalai/RolServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 69d5994f6638417812e7e7fe1e69365766d9093b | Implementar HU-67: listar documentos pendientes de revision por abogado | - IDocumentoRepository: nuevo query derivado<br>  findByExpedienteOwnerUserIdAndProcessingStatusInOrderByCreatedAtAsc<br>  para traer documentos de todos los expedientes de un abogado por<br>  estado de procesamiento.<br>- IDocumentoService/DocumentoServiceImplement: nuevo metodo<br>  listarPendientesRevision(abogadoId, status); valida que el abogado<br>  exista (ResourceNotFoundException -&gt; 404) y por defecto filtra los<br>  estados UPLOADED, PROCESSING y ERROR (pendientes de completar<br>  procesamiento); admite acotar a un unico estado.<br>- DocumentoController: GET /api/documents/pending-review/{abogadoId}<br>  devuelve titulo (fileName) y expediente (caseId) de cada documento,<br>  reutilizando DocumentoResponseDTO.<br>- Pruebas unitarias y de controller cubriendo CA-01, CA-02 (lista<br>  vacia -&gt; 200) y CA-03 (abogado inexistente -&gt; 404). | 2026-10-04T23:26:02-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | src/main/java/pe/edu/upc/legalai/controllers/DocumentoController.java, src/main/java/pe/edu/upc/legalai/repositories/IDocumentoRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/DocumentoServiceImplement.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/IDocumentoService.java, src/test/java/pe/edu/upc/legalai/DocumentoControllerTest.java, src/test/java/pe/edu/upc/legalai/DocumentoServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 48d68753b6fb002533a8176afcae21767531ef93 | Implementar HU-66: listar expedientes por estado y fecha de apertura | - IExpedienteRepository ahora extiende JpaSpecificationExecutor y se<br>  agrega ExpedienteSpecifications con filtros opcionales por estado y<br>  rango de fecha de apertura, siempre acotados al dueno autenticado.<br>- IExpedienteService/ExpedienteServiceImplement: nuevo metodo<br>  listarPorEstadoYFecha, valida que openedFrom no sea posterior a<br>  openedTo (BadRequestException -&gt; 400).<br>- ExpedienteController: GET /api/cases admite status, openedFrom y<br>  openedTo opcionales; sin parametros conserva el listado original.<br>- Se restaura spring-boot-starter-test en pom.xml (se habia eliminado)<br>  y se agregan pruebas unitarias e de controller cubriendo CA-01,<br>  CA-02 (lista vacia -&gt; 200) y CA-03 (estado invalido -&gt; 400). | 2026-10-04T23:25:54-05:00 | Jheanpiere Alejandro Cerdan Sigüeñas | pom.xml, src/main/java/pe/edu/upc/legalai/controllers/ExpedienteController.java, src/main/java/pe/edu/upc/legalai/repositories/ExpedienteSpecifications.java, src/main/java/pe/edu/upc/legalai/repositories/IExpedienteRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/ExpedienteServiceImplement.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/IExpedienteService.java, src/test/java/pe/edu/upc/legalai/ExpedienteControllerTest.java, src/test/java/pe/edu/upc/legalai/ExpedienteServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | addb4dcdc130cd48a03bbb5c86c414b57218359a | completar CRUD de summaries | (vacío) | 2026-10-04T22:46:48-05:00 | GiraldoMario | src/main/java/pe/edu/upc/legalai/controllers/SummariesController.java, src/main/java/pe/edu/upc/legalai/dtos/request/SummariesRequestDTO.java, src/main/java/pe/edu/upc/legalai/dtos/response/SummariesResponseDTO.java, src/main/java/pe/edu/upc/legalai/repositories/ISummariesRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/SummariesServiceImplement.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/ISummariesService.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 9e7dcf73e107630502d02fcc82ddaded71fe5148 | completar CRUD de drafts | (vacío) | 2026-10-04T22:29:35-05:00 | GiraldoMario | src/main/java/pe/edu/upc/legalai/controllers/DraftsController.java, src/main/java/pe/edu/upc/legalai/dtos/request/DraftsRequestDTO.java, src/main/java/pe/edu/upc/legalai/dtos/response/DraftsResponseDTO.java, src/main/java/pe/edu/upc/legalai/repositories/IDraftsRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/DraftsServiceImplement.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/IDraftsService.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | origin/Mauricio-Osorio-Chalco | 002522162bf5f3e5bcbbac59ee893e31c5af7904 | historias de usuario 63 y 69 | (vacío) | 2026-10-04T22:29:16-05:00 | MauricioOsorioC | src/main/java/pe/edu/upc/legalai/controllers/ChatController.java, src/main/java/pe/edu/upc/legalai/controllers/ExpedienteController.java, src/main/java/pe/edu/upc/legalai/dtos/response/ExpedienteAbiertoConAbogadoResponseDTO.java, src/main/java/pe/edu/upc/legalai/repositories/IExpedienteRepository.java, src/main/java/pe/edu/upc/legalai/repositories/ISesionChatRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/ChatServiceImpl.java, src/main/java/pe/edu/upc/legalai/servicesimplements/ExpedienteServiceImplement.java, src/main/java/pe/edu/upc/legalai/servicesimplements/SesionChatServiceImplement.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/ChatService.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/IExpedienteService.java; y 1 archivos más (ver diff del commit) | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | e717742a1a8955c0c7e0e801ded6bc1891b05795 |    feat: HU-61 agrega query de cantidad de sesiones de chat por expediente | - Query JPQL en IExpedienteRepository que cuenta sesiones de chat por expediente<br>   - Incluye expedientes sin sesiones (LEFT JOIN) y filtra por usuario autenticado<br>   - Endpoint GET /api/cases/chat-session-count | 2026-10-04T20:52:52-05:00 | Joshua Gasco | src/main/java/pe/edu/upc/legalai/controllers/ExpedienteController.java, src/main/java/pe/edu/upc/legalai/dtos/response/ExpedienteCantidadSesionesResponseDTO.java, src/main/java/pe/edu/upc/legalai/repositories/IExpedienteRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/ExpedienteServiceImplement.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/IExpedienteService.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 78258db463cb79557b377cdb942add7609ecb838 | Queries y CRUDs  para HU68 y HU70 | (vacío) | 2026-10-04T20:15:21-05:00 | S3V3π | src/main/java/pe/edu/upc/legalai/controllers/AuditLogController.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | e3ff8fda783fd451f041ab9bdd5fd77154d2882e | Queries y CRUDs  para HU68 y HU70 | (vacío) | 2026-10-04T20:15:21-05:00 | S3V3π | src/main/java/pe/edu/upc/legalai/controllers/AuditLogController.java, src/main/java/pe/edu/upc/legalai/controllers/ClienteController.java, src/main/java/pe/edu/upc/legalai/controllers/SesionChatController.java, src/main/java/pe/edu/upc/legalai/repositories/IExpedienteRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/AuditLogServiceImpl.java, src/main/java/pe/edu/upc/legalai/servicesimplements/ExpedienteServiceImplement.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/AuditLogService.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/IExpedienteService.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 0127672a41cc8cff7ed41212c219cfb497f4be06 | feat: HU-42 agrega query de cantidad de documentos por cliente | - Query JPQL en IClienteRepository que cuenta documentos por cliente<br>- Incluye clientes sin documentos (LEFT JOIN) y filtra por usuario autenticado<br>- Endpoint GET /api/clients/document-count | 2026-10-04T19:58:18-05:00 | Joshua Gasco | src/main/java/pe/edu/upc/legalai/controllers/ClienteController.java, src/main/java/pe/edu/upc/legalai/dtos/response/ClienteCantidadDocumentosResponseDTO.java, src/main/java/pe/edu/upc/legalai/repositories/IClienteRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/ClienteServiceImplement.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/IClienteService.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | df3cd1ba312640376642db58d65a186627760ab8 | Finalize LegalAI backend and public API | (vacío) | 2026-10-01T13:36:40-05:00 | S3V3π | README.md, database/migrations/20261004_citations_document_retention.sql, database/migrations/README.md, docs/chat.md, docs/document-chunks.md, docs/pdf-text-processing.md, docs/rag.md, docs/semantic-search.md, pom.xml, src/main/java/pe/edu/upc/legalai/controllers/AuditLogController.java; y 53 archivos más (ver diff del commit) | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | c6ace91d94deb3d16cb4367277145e106e9380da | Refactorizar estructura arquitectonica segun convenciones academicas | (vacío) | 2026-10-01T11:06:36-05:00 | S3V3π | src/main/java/pe/edu/upc/legalai/DTOs/request/AuthLoginRequestDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/request/AuthRegisterRequestDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/request/ChatCreateSessionRequestDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/request/ChatHistoryTurnDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/request/ChatSendMessageRequestDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/request/ChatUpdateSessionRequestDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/request/ClienteRequestDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/request/DocumentoRequestDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/request/ExpedienteRequestDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/request/IAContextRequestDTO.java; y 142 archivos más (ver diff del commit) | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 4d6c900f1b67dd03dd28303631fa97ea3b431408 | Completar RAG, embeddings y chat antes de refactor arquitectonico | (vacío) | 2026-10-01T10:45:47-05:00 | S3V3π | database/migrations/20261002_chunk_embeddings.sql, database/migrations/20261003_chat_sessions_documents.sql, database/migrations/README.md, docs/chat.md, docs/document-chunks.md, docs/rag.md, docs/semantic-search.md, src/main/java/pe/edu/upc/legalai/DTOs/request/ChatCreateSessionRequestDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/request/ChatHistoryTurnDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/request/ChatSendMessageRequestDTO.java; y 56 archivos más (ver diff del commit) | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 27ca57cff0117e03463ce5765c4b21c67f7d0342 | Agregar pruebas de ExpedienteServiceImpl y marcar mvnw ejecutable | Cubre las reglas de negocio de fechas de apertura/cierre (sin<br>cobertura previa): rechazo de fecha de cierre en expediente abierto,<br>rechazo de cierre anterior a la apertura, asignacion automatica de<br>fecha de cierre y disparo condicional del evento de auditoria<br>CLOSE_CASE. Tambien se marca mvnw como ejecutable (se resetea el<br>bit tras cada clone en Unix, causando 'permission denied'). | 2026-09-30T01:46:11-05:00 | jheanpierecerdan | src/test/java/pe/edu/upc/legalai/ExpedienteServiceImplTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 3cc523dafc583c640d6d7cb6b8c778c4c670123e | Validar rango de fechas invertido en filtros de AuditLog | Antes, pasar 'from' posterior a 'to' devolvia una pagina vacia<br>silenciosamente. Ahora se rechaza con 400 y un mensaje claro. | 2026-09-30T01:41:51-05:00 | jheanpierecerdan | src/main/java/pe/edu/upc/legalai/servicesimplements/AuditLogServiceImpl.java, src/test/java/pe/edu/upc/legalai/AuditLogControllerTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | e563daa226aee5b5a6bd90967e8068f7dca91468 | Agregar paginacion y filtros a la consulta de AuditLog | Reemplaza el listado plano de GET /api/audit-logs por una version<br>paginada (Page&lt;AuditLogResponseDTO&gt;) con filtros opcionales por<br>usuario, accion, tipo de entidad y rango de fechas, usando<br>JpaSpecificationExecutor. Se actualizan los tests existentes al<br>nuevo contrato y se agrega uno para verificar que los filtros se<br>pasan correctamente al servicio. | 2026-09-30T00:55:27-05:00 | jheanpierecerdan | src/main/java/pe/edu/upc/legalai/controllers/AuditLogController.java, src/main/java/pe/edu/upc/legalai/repositories/AuditLogRepository.java, src/main/java/pe/edu/upc/legalai/repositories/AuditLogSpecifications.java, src/main/java/pe/edu/upc/legalai/servicesimplements/AuditLogServiceImpl.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/AuditLogService.java, src/test/java/pe/edu/upc/legalai/AuditLogControllerTest.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | e71ee6075829156ce0122e27c7fab01b896cddbc | Agregar consulta de solo lectura para AuditLog | AuditLog ya se registraba automaticamente en las operaciones de<br>Cliente, Documento, Expediente y Auth, pero no existia forma de<br>consultarlo via API. Se agregan endpoints GET (listar, por id,<br>por usuario) sin modificar el metodo registrar() existente. | 2026-09-30T00:43:53-05:00 | jheanpierecerdan | src/main/java/pe/edu/upc/legalai/DTOs/response/AuditLogResponseDTO.java, src/main/java/pe/edu/upc/legalai/controllers/AuditLogController.java, src/main/java/pe/edu/upc/legalai/repositories/AuditLogRepository.java, src/main/java/pe/edu/upc/legalai/servicesimplements/AuditLogServiceImpl.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/AuditLogService.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 29c29cf63ff11ad1045df21cd9ba411bdf5a61a2 | Subir Documentos y extraccion de informacion | (vacío) | 2026-09-29T22:14:01-05:00 | S3V3π | .gitignore, README.md, database/migrations/20260929_drop_legacy_documents_processed.sql, database/migrations/20260930_document_text_processing.sql, database/migrations/20261001_document_chunks.sql, database/migrations/README.md, docs/document-chunks.md, docs/pdf-text-processing.md, pom.xml, src/main/java/pe/edu/upc/legalai/DTOs/response/ChunkGenerationResponseDTO.java; y 34 archivos más (ver diff del commit) | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | e8e4d3104536fe59c2d21dea1cb52c05fb01f017 | Integrar Gemini y mejorar resiliencia de IA | (vacío) | 2026-09-29T14:41:58-05:00 | S3V3π | .gitignore, src/main/java/pe/edu/upc/legalai/DTOs/request/IARequestDTO.java, src/main/java/pe/edu/upc/legalai/DTOs/response/IAResponseDTO.java, src/main/java/pe/edu/upc/legalai/config/GeminiConfig.java, src/main/java/pe/edu/upc/legalai/controllers/IAController.java, src/main/java/pe/edu/upc/legalai/exceptions/GlobalExceptionHandler.java, src/main/java/pe/edu/upc/legalai/exceptions/IAServiceException.java, src/main/java/pe/edu/upc/legalai/servicesimplements/GeminiIAServiceImpl.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/IAService.java, src/main/resources/application-local.properties; y 4 archivos más (ver diff del commit) | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | d7f4fbcef7b1f31e226d2b23179506716c0f79f8 | framework despliegue | (vacío) | 2026-09-27T18:45:27-05:00 | S3V3π | src/main/resources/application.properties | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | bd3700ef6bb72f37586572cc124b4c027dd1f52c | JWT despliegue | (vacío) | 2026-09-27T18:29:40-05:00 | S3V3π | src/main/resources/application.properties | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | 3ea020ae58ae1befb4989c90880db033536cc732 | feat: agrega entidad SesionChat con endpoints CRUD | - Crea la entidad SesionChat mapeada a la tabla chat_sessions<br>- Relaciona las sesiones con Expediente (case_id) y Usuario (user_id)<br>- Agrega endpoints en /api/cases/{caseId}/chat-sessions y /api/chat-sessions<br>- Valida propiedad: cada usuario solo accede a sus expedientes y sesiones | 2026-09-23T18:38:37-05:00 | Joshua Gasco | src/main/java/pe/edu/upc/legalai/controllers/SesionChatController.java, src/main/java/pe/edu/upc/legalai/entities/SesionChat.java, src/main/java/pe/edu/upc/legalai/repositories/SesionChatRepository.java, src/main/java/pe/edu/upc/legalai/schemas/dtos/request/SesionChatRequestDTO.java, src/main/java/pe/edu/upc/legalai/schemas/dtos/response/SesionChatResponseDTO.java, src/main/java/pe/edu/upc/legalai/servicesimplements/SesionChatServiceImpl.java, src/main/java/pe/edu/upc/legalai/servicesinterfaces/SesionChatService.java | P |
| [LegalAI](https://github.com/SlayerBlank/LegalAI) | Luis-Anticona-Celis, Mauricio-Osorio-Chalco, main, origin, origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas, origin/Joshua-Gasco-Cabrejos, origin/Luis-Anticona-Celis, origin/Mario-Giraldo, origin/Mauricio-Osorio-Chalco, origin/chore/ignorar-env, origin/feature/busqueda-semantica, origin/main | f71f4a795449b3146de2202aa779e4d27eeac388 | feat: completar backend LegalAI con JWT, auditoria y pruebas | (vacío) | 2026-09-23T11:04:53-05:00 | S3V3π | README.md, src/main/java/pe/edu/upc/legalai/Application.java, src/main/java/pe/edu/upc/legalai/LegalAiApplication.java, src/main/java/pe/edu/upc/legalai/config/OpenApiConfig.java, src/main/java/pe/edu/upc/legalai/controllers/AuthController.java, src/main/java/pe/edu/upc/legalai/controllers/ClientController.java, src/main/java/pe/edu/upc/legalai/controllers/ClienteController.java, src/main/java/pe/edu/upc/legalai/controllers/DocumentController.java, src/main/java/pe/edu/upc/legalai/controllers/DocumentoController.java, src/main/java/pe/edu/upc/legalai/controllers/ExpedienteController.java; y 87 archivos más (ver diff del commit) | P |

#### Ramas y merges identificables

Snapshot de refs locales; no se actualizó el remoto. Las ramas de autores no constituyen por sí solas prueba de identidad, autoría o sprint.

```text
  Luis-Anticona-Celis                                 5105c90 [origin/Luis-Anticona-Celis: ahead 1] feat: completar usuarios roles y citaciones IA
  Mario-Giraldo                                       a91c087 [origin/Mario-Giraldo: behind 145] TEST de prueba agrege las tablas que se me asigno
  Mauricio-Osorio-Chalco                              9999268 [origin/Mauricio-Osorio-Chalco: behind 1] Merge pull request #42 from SlayerBlank/Joshua-Gasco-Cabrejos
* main                                                cdb69ca [origin/main] Merge pull request #64 from SlayerBlank/Mario-Giraldo
  remotes/origin/HEAD                                 -> origin/main
  remotes/origin/Jheanpiere-Alejandro-Cerdan-Sigüeñas 14dd6fe fix: corregir HU de Sprint 1 y 2 de Jheanpiere segun revision de CA y TA
  remotes/origin/Joshua-Gasco-Cabrejos                70f0466 Merge remote-tracking branch 'origin/main' into Joshua-Gasco-Cabrejos
  remotes/origin/Luis-Anticona-Celis                  f3be1ef Nada4
  remotes/origin/Mario-Giraldo                        8e38f22 Implementa generación de borradores y resúmenes con IA
  remotes/origin/Mauricio-Osorio-Chalco               0025221 historias de usuario 63 y 69
  remotes/origin/chore/ignorar-env                    982ec88 chore: ignorar archivos .env para no subir claves (GEMINI_API_KEY)
  remotes/origin/feature/busqueda-semantica           5f4b123 feat(hu-101): publicar endpoints de búsqueda semántica
  remotes/origin/main                                 cdb69ca Merge pull request #64 from SlayerBlank/Mario-Giraldo
```

#### Contribuciones por identidad Git literal

Conteos de commits únicos alcanzables por HEAD y por --all (incluye ramas locales/remotas y merges; evita contar un commit dos veces por estar en varias refs). “No merge” distingue commits de cambios de los de integración. No se consolidan alias. Archivos/módulos de los commits sin merge se obtienen de diff-tree; el ranking por frecuencia solo identifica áreas de cambio, no calidad, esfuerzo ni responsabilidad exclusiva.

| Autor literal | Commits HEAD | Commits --all | No merge --all | Merges --all | Principales archivos y aportes comprobables (muestras) |
|---|---|---|---|---|---|
| Jheanpiere Alejandro Cerdan Sigüeñas | 47 | 47 | 17 | 30 | src/test/java/pe/edu/upc/legalai/DocumentoServiceImplTest.java (3); src/main/java/pe/edu/upc/legalai/servicesimplements/DocumentoServiceImplement.java (3); src/main/java/pe/edu/upc/legalai/servicesimplements/ExpedienteServiceImplement.java (2); src/test/java/pe/edu/upc/legalai/DocumentoControllerTest.java (2); src/main/java/pe/edu/upc/legalai/servicesinterfaces/IDocumentoService.java (2); src/test/java/pe/edu/upc/legalai/AuditLogServiceImplTest.java (2); src/main/java/pe/edu/upc/legalai/controllers/DocumentoController.java (2) — 982ec88: chore: ignorar archivos .env para no subir claves (GEMINI_API_KEY); 14dd6fe: fix: corregir HU de Sprint 1 y 2 de Jheanpiere segun revision de CA y TA; 67c9dd9: fix: seguridad y limpieza en documentos y auditoria |
| S3V3π | 40 | 40 | 32 | 8 | src/main/resources/application.properties (11); README.md (9); src/test/java/pe/edu/upc/legalai/LegalAiApplicationTests.java (7); src/main/java/pe/edu/upc/legalai/controllers/ClienteController.java (7); src/main/java/pe/edu/upc/legalai/servicesimplements/DocumentoProcessingServiceImpl.java (6); src/test/java/pe/edu/upc/legalai/ChatServiceTest.java (6); src/main/java/pe/edu/upc/legalai/controllers/UsuarioController.java (6) — e50667d: Prepare CORS para Railway-Render; 9ddbeaa: Ultimis; 5105c90: feat: completar usuarios roles y citaciones IA |
| Luis Daniel Anticona Celis | 17 | 17 | 3 | 14 | README.md (3) — f3be1ef: Nada4; afab80e: Initialize README.md with project overview and details; 7b71613: Initialize README.md with project overview and details |
| jheanpierecerdan | 15 | 15 | 15 | 0 | src/test/java/pe/edu/upc/legalai/AuditLogControllerTest.java (3); src/main/java/pe/edu/upc/legalai/servicesimplements/AuditLogServiceImpl.java (3); src/main/java/pe/edu/upc/legalai/repositories/AuditLogRepository.java (2); src/main/java/pe/edu/upc/legalai/controllers/AuditLogController.java (2); src/main/java/pe/edu/upc/legalai/servicesinterfaces/AuditLogService.java (2); src/test/java/pe/edu/upc/legalai/ClienteControllerTest.java (1); src/test/java/pe/edu/upc/legalai/UsuarioControllerTest.java (1) — 27ca57c: Agregar pruebas de ExpedienteServiceImpl y marcar mvnw ejecutable; 3cc523d: Validar rango de fechas invertido en filtros de AuditLog; 92a670f: Documentar endpoints de auditoria y fragmentos en el README |
| GiraldoMario | 11 | 11 | 11 | 0 | src/main/java/pe/edu/upc/legalai/controllers/SummariesController.java (4); src/main/java/pe/edu/upc/legalai/controllers/DraftsController.java (4); src/main/java/pe/edu/upc/legalai/dtos/request/SummariesRequestDTO.java (3); src/main/java/pe/edu/upc/legalai/dtos/request/DraftsRequestDTO.java (3); src/main/java/pe/edu/upc/legalai/servicesimplements/DraftsServiceImplement.java (2); src/main/java/pe/edu/upc/legalai/repositories/IDraftsRepository.java (2); src/main/java/pe/edu/upc/legalai/servicesinterfaces/ISummariesService.java (2) — 8e38f22: Implementa generación de borradores y resúmenes con IA; a1072c6: HU-65-Consultar resúmenes por expediente, tipo y fecha de creación; d63d62d: HU-64-Consultar borradores de un expediente por estado y fecha de modificación |
| Giraldo Baldeon Mario | 10 | 10 | 0 | 10 |  —  |
| Mauricio | 4 | 4 | 3 | 1 | src/main/java/pe/edu/upc/legalai/controllers/ClientController.java (2); src/main/java/pe/edu/upc/legalai/entities/Mensajes.java (1); src/main/java/pe/edu/upc/legalai/entities/CitacionesIA.java (1) — 0b633ca: Actualizar con main; ff76322: nuevas entidades Mensajes (Chat_Messages) y CitacionesIA (AI_Citations); 21e7e46: cambio en clientecontroller.java |
| Joshua Gasco | 4 | 4 | 3 | 1 | src/main/java/pe/edu/upc/legalai/entities/SesionChat.java (1); src/main/java/pe/edu/upc/legalai/repositories/SesionChatRepository.java (1); src/main/java/pe/edu/upc/legalai/servicesinterfaces/IClienteService.java (1); src/main/java/pe/edu/upc/legalai/controllers/SesionChatController.java (1); src/main/java/pe/edu/upc/legalai/servicesimplements/SesionChatServiceImpl.java (1); src/main/java/pe/edu/upc/legalai/servicesinterfaces/SesionChatService.java (1); src/main/java/pe/edu/upc/legalai/schemas/dtos/request/SesionChatRequestDTO.java (1) — e717742:    feat: HU-61 agrega query de cantidad de sesiones de chat por expediente; 0127672: feat: HU-42 agrega query de cantidad de documentos por cliente; 3ea020a: feat: agrega entidad SesionChat con endpoints CRUD |
| Mario Giraldo | 1 | 1 | 1 | 0 | src/main/java/pe/edu/upc/legalai/entities/Sumaries.java (1); src/main/java/pe/edu/upc/legalai/entities/Drafts.java (1) — a91c087: TEST de prueba agrege las tablas que se me asigno |
| Proyectos | 1 | 1 | 1 | 0 | src/main/java/pe/edu/upc/legalai/schemas/dtos/response/RolResponseDTO.java (1); src/main/java/pe/edu/upc/legalai/schemas/dtos/response/ExpedienteResponseDTO.java (1); src/main/java/pe/edu/upc/legalai/schemas/dtos/response/UsuarioResponseDTO.java (1); src/main/java/pe/edu/upc/legalai/servicesimplements/ClienteServiceImpl.java (1); src/main/java/pe/edu/upc/legalai/servicesimplements/AuthServiceImpl.java (1); src/main/java/pe/edu/upc/legalai/schemas/dtos/request/ExpedienteRequestDTO.java (1); src/main/java/pe/edu/upc/legalai/schemas/dtos/request/DocumentoRequestDTO.java (1) — ccd2548: feat: cambios realizados |
| JoshGasco | 1 | 1 | 1 | 0 | src/test/java/pe/edu/upc/legalai/SemanticSearchControllerTest.java (1); src/main/java/pe/edu/upc/legalai/controllers/SemanticSearchController.java (1) — 5f4b123: feat(hu-101): publicar endpoints de búsqueda semántica |
| MauricioOsorioC | 0 | 1 | 1 | 0 | src/main/java/pe/edu/upc/legalai/servicesimplements/SesionChatServiceImplement.java (1); src/main/java/pe/edu/upc/legalai/servicesimplements/ExpedienteServiceImplement.java (1); src/main/java/pe/edu/upc/legalai/servicesinterfaces/ChatService.java (1); src/main/java/pe/edu/upc/legalai/servicesinterfaces/ISesionChatService.java (1); src/main/java/pe/edu/upc/legalai/servicesinterfaces/IExpedienteService.java (1); src/main/java/pe/edu/upc/legalai/servicesimplements/ChatServiceImpl.java (1); src/main/java/pe/edu/upc/legalai/controllers/ExpedienteController.java (1) — 0025221: historias de usuario 63 y 69 |
| Mauricio Osorio | 1 | 1 | 0 | 1 |  —  |

Total HEAD: 152 commits; total --all: 153. Los merges PR #64 (Mario-Giraldo), #63 (chore/ignorar-env), #62 (Jheanpiere), #61 (feature/busqueda-semantica) y otros figuran en el historial; sus nombres son mensajes Git, no consultas a GitHub sobre reviews o aprobaciones.

### F. Execution Evidence — pruebas y reportes conservados

Pruebas disponibles en src/test/java/pe/edu/upc/legalai. El inventario siguiente conserva nombres reales de métodos @Test. Los reportes se leyeron de target/surefire-reports, directorio ignorado por Git. No se imprimen propiedades completas, variables de entorno, stdout ni datos sensibles de XML. No se ejecutó Maven. Los resultados pertenecen al artefacto conservado y no se atribuyen automáticamente a HEAD o a un sprint.

| Clase de prueba / fuente | Métodos @Test disponibles | Reporte local: pruebas / fallos / errores / omitidas | Modificación del XML (UTC; no fecha certificada de ejecución) |
|---|---|---|---|
| [AuditLogServiceImplTest](src/test/java/pe/edu/upc/legalai/AuditLogServiceImplTest.java) | registrarGuardaElLogConLosDatosRecibidos; buscarSinRolAdminLanzaAccessDenied; buscarConRangoDeFechasInvertidoLanzaBadRequest; buscarConservaPaginacionOrdenYDatosDelRegistro; buscarConsultaAcademicaSinRolAdminLanzaAccessDenied; buscarConsultaAcademicaConMenosDeDosFiltrosLanzaBadRequest; buscarConsultaAcademicaConFechasInvertidasLanzaBadRequest; buscarConsultaAcademicaConDosFiltrosDelegaConOrdenDeterministico; obtenerPorIdSinRolAdminLanzaAccessDenied; obtenerPorIdInexistenteLanzaResourceNotFound; obtenerPorIdExistenteDevuelveElDto; listarPorUsuarioSinRolAdminLanzaAccessDenied; listarPorUsuarioConservaOrdenDelRepositorio | 13 / 0 / 0 / 0 | 2026-11-27T17:03:19Z |
| [AuthServiceImplTest](src/test/java/pe/edu/upc/legalai/AuthServiceImplTest.java) | registrarConEmailYaExistenteLanzaDuplicateResource; registrarConContrasenaMuyLargaLanzaBadRequest; registrarExitosoNormalizaEmailYDevuelveToken; loginConCredencialesInvalidasLanzaUnauthorized; loginExitosoRegistraAuditoriaYDevuelveToken | 5 / 0 / 0 / 0 | 2026-11-27T17:03:19Z |
| [ChatAuditServiceTest](src/test/java/pe/edu/upc/legalai/ChatAuditServiceTest.java) | registrarDelegaEnAuditLogServiceConEntityTypeChatSession; registrarFalloDelegaEnAuditLogServiceConEntityTypeChatSession | 2 / 0 / 0 / 0 | 2026-11-27T17:03:19Z |
| [CitacionesIAServiceImplTest](src/test/java/pe/edu/upc/legalai/CitacionesIAServiceImplTest.java) | registrarConMensajeQueNoEsDelAsistenteLanzaResourceNotFound; registrarConSesionDeOtroUsuarioLanzaResourceNotFound; registrarConFuentesNulasLanzaBadRequest; registrarConFuenteInvalidaLanzaBadRequest; registrarConDistanciaNoFinitaLanzaBadRequest; registrarConDocumentoDeFuenteNoDisponibleLanzaResourceNotFound; registrarConDocumentoDeOtroExpedienteLanzaResourceNotFound; registrarConSesionAcotadaADocumentoDistintoLanzaResourceNotFound; registrarConChunkInexistenteLanzaResourceNotFound; registrarConChunkDeOtroDocumentoLanzaResourceNotFound; registrarExitosoDeduplicaChunksYCalculaRelevanceScore; listarPorMensajeConMensajeInexistenteLanzaResourceNotFound; listarPorMensajeDevuelveLasCitacionesMapeadas | 13 / 0 / 0 / 0 | 2026-11-27T17:03:20Z |
| [ClienteControllerTest](src/test/java/pe/edu/upc/legalai/ClienteControllerTest.java) | filtrarExpedientesDeClienteDelegaFiltrosHU068; listarExpedientesSinFiltroConservaElEndpointExistente; registrarClienteValidoDevuelve201; registrarClienteSinNombreDevuelve400ConMensajeComprensible; registrarClienteConCorreoInvalidoDevuelve400; registrarClienteConTipoInvalidoDevuelve400 | 6 / 0 / 0 / 0 | 2026-11-27T17:03:21Z |
| [ClienteServiceImplTest](src/test/java/pe/edu/upc/legalai/ClienteServiceImplTest.java) | registrarAsociaElClienteAlUsuarioAutenticadoYAuditoria; buscarPorIdInexistenteLanzaResourceNotFound; actualizarModificaLosDatosYRegistraAuditoria; eliminarBorraElClientePropioYRegistraAuditoria | 4 / 0 / 0 / 0 | 2026-11-27T17:03:21Z |
| [CorsSecurityTest](src/test/java/pe/edu/upc/legalai/CorsSecurityTest.java) | preflightAllowsConfiguredOriginsAndAllEndpointMethodsWithoutJwt; rejectsUnlistedOrigin; localDefaultsWorkWithoutEnvironmentVariable; publicAuthAndAuthenticatedRequestsRetainCorsHeaders; jwtFilterSkipsOptionsEvenWithInvalidBearerHeader | 5 / 0 / 0 / 0 | 2026-11-27T17:03:22Z |
| [DocumentChunkServiceImplTest](src/test/java/pe/edu/upc/legalai/DocumentChunkServiceImplTest.java) | generarConDocumentoInexistenteLanzaResourceNotFound; generarConDocumentoNoProcesadoLanzaBadRequest; generarSinTextoExtraidoLanzaBadRequest; generarConFragmentosVaciosLanzaBadRequest; generarExitosoBorraLosChunksPreviosYGuardaLosNuevos; generarConFalloDeRepositorioEnvuelveEnChunkGenerationException; listarConDocumentoAjenoLanzaResourceNotFound; listarDevuelveLosChunksOrdenadosPorIndice | 8 / 0 / 0 / 0 | 2026-11-27T17:03:22Z |
| [DocumentoControllerTest](src/test/java/pe/edu/upc/legalai/DocumentoControllerTest.java) | listarPendientesRevisionSinFiltroDevuelveElListadoDelAbogadoIndicadoHU67; listarPendientesRevisionConFiltroDeEstadoDelegaEseEstado; listarPendientesRevisionSinRegistrosDevuelve200YListaVacia; listarPendientesRevisionConAbogadoInexistenteDevuelve404; actualizarCategoriaDevuelve200ConElDocumento; actualizarConCategoriaMuyLargaDevuelve400SinLlamarAlServicio; actualizarDocumentoAjenoDevuelve404; descargarDevuelvePdfConContentDisposition; descargarDocumentoSinArchivoDevuelve404; textoDeDocumentoSinProcesarInformaSuEstado | 10 / 0 / 0 / 0 | 2026-11-27T17:03:23Z |
| [DocumentoDownloadServiceImplTest](src/test/java/pe/edu/upc/legalai/DocumentoDownloadServiceImplTest.java) | descargarDevuelveElArchivoOriginalConSuNombreYTamano; descargarDocumentoAjenoLanzaResourceNotFound; descargarDocumentoSinArchivoEnStorageLanzaResourceNotFound; descargarDocumentoSinCargaVerificableLanzaResourceNotFound | 4 / 0 / 0 / 0 | 2026-11-27T17:03:23Z |
| [DocumentoPreparationServiceImplTest](src/test/java/pe/edu/upc/legalai/DocumentoPreparationServiceImplTest.java) | prepararDocumentoProcesadoGeneraFragmentosYEmbeddings; prepararDocumentoSinTextoLoProcesaPrimero; siFallanLosEmbeddingsElDocumentoQuedaEnErrorYSeAudita; siFallaLaExtraccionNoSeMarcaErrorDesdeLaPreparacion; prepararDocumentoQueSeEstaProcesandoLanzaConflicto; prepararDocumentoAjenoLanzaResourceNotFound; estadoDeDocumentoEnErrorConTextoNoEstaListo; estadoDeDocumentoEnErrorSinTextoEsErrorDeExtraccion | 8 / 0 / 0 / 0 | 2026-11-27T17:03:23Z |
| [DocumentoProcessingServiceImplTest](src/test/java/pe/edu/upc/legalai/DocumentoProcessingServiceImplTest.java) | obtenerTextoDeDocumentoProcesadoDevuelveElTexto; obtenerTextoDeDocumentoSinProcesarInformaElEstado; obtenerTextoDeDocumentoConErrorInformaQueSePuedeReintentar; obtenerTextoDeDocumentoAjenoLanzaResourceNotFound; procesarExtraeYGuardaElTextoDelPdf; procesarPdfSinTextoMarcaErrorYLanzaBadRequest; procesarDocumentoAjenoLanzaResourceNotFound; procesarDocumentoQueSeEstaProcesandoLanzaConflicto; procesarDocumentoTrabadoEnProcessingPermiteReintentar; procesamientoEnCursoSoloSiEstaEnProcessingYEsReciente | 10 / 0 / 0 / 0 | 2026-11-27T17:03:24Z |
| [DocumentoServiceImplTest](src/test/java/pe/edu/upc/legalai/DocumentoServiceImplTest.java) | listarPendientesRevisionSinFiltroUsaUploadedProcessingYError; listarPendientesRevisionConFiltroConsultaSoloEseEstado; listarPendientesRevisionSinResultadosDevuelveListaVacia; listarPendientesRevisionConAbogadoInexistenteLanzaResourceNotFound; eliminarBorraElDocumentoPropio; listarPendientesRevisionDeOtroAbogadoSinSerAdminDevuelve404; listarPendientesRevisionDeOtroAbogadoSiendoAdminEstaPermitido; eliminarBorraTambienElPdfVerificadoDelStorage; eliminarConservaElArchivoSiNoTieneCargaVerificable; listarPendientesRevisionIncluyeElTituloDelExpediente; listarPendientesRevisionConEstadoNoPendienteLanzaBadRequest; actualizarCambiaSoloLaCategoriaDelDocumentoPropio; actualizarConCategoriaVaciaLaElimina; actualizarDocumentoAjenoLanzaResourceNotFoundYNoGuarda; subirArchivoGuardaElPdfMedianteDocumentStorageYAsociaElExpediente; subirArchivoQueNoEsPdfLanzaBadRequestSinGuardar; subirArchivoConCabeceraFalsaLanzaBadRequestSinGuardar; subirArchivoAExpedienteAjenoLanzaResourceNotFound | 18 / 0 / 0 / 0 | 2026-11-27T17:03:24Z |
| [DraftsServiceImplTest](src/test/java/pe/edu/upc/legalai/DraftsServiceImplTest.java) | registrarAsociaElExpedientePropioYElUsuarioAutenticado; registrarConExpedienteAjenoLanzaResourceNotFound; listarPorUsuarioAutenticadoDelegaConElUserIdDosVeces; buscarPorIdConIdInvalidoLanzaBadRequest; buscarPorIdInexistenteLanzaResourceNotFound; actualizarModificaLosDatosYRegistraAuditoria; eliminarBorraElBorradorPropioYRegistraAuditoria; actualizarBorradorAjenoLanzaResourceNotFoundYNoGuarda; eliminarBorradorAjenoLanzaResourceNotFoundYNoBorra | 9 / 0 / 0 / 0 | 2026-11-27T17:03:24Z |
| [ExpedienteControllerTest](src/test/java/pe/edu/upc/legalai/ExpedienteControllerTest.java) | listarSinParametrosUsaElListadoDelUsuarioAutenticado; listarConEstadoYFechasDelegaEnElFiltroHU66; listarConSoloEstadoDelegaEnElFiltroConFechasNulas; listarSinCoincidenciasDevuelve200YListaVaciaCA02; listarConEstadoInvalidoDevuelve400CA03 | 5 / 0 / 0 / 0 | 2026-11-27T17:03:24Z |
| [ExpedienteServiceImplTest](src/test/java/pe/edu/upc/legalai/ExpedienteServiceImplTest.java) | registrarSinEstadoNiFechaUsaOpenYFechaActual; listarPorEstadoYFechaDelegaEnElRepositorioConLosFiltrosYElUsuarioAutenticado; listarPorEstadoYFechaSinFiltrosNoLanzaErrorYConsultaAlRepositorio; listarPorEstadoYFechaConRangoInvertidoLanzaBadRequestYNoConsultaElRepositorio; filtrarPorClienteEstadoYFechaUsaUsuarioAutenticadoYLimitesInclusivos; filtrarPorClienteEstadoYFechaConRangoInvertidoLanzaBadRequest; filtrarPorClienteAjenoNoConsultaExpedientes; filtrarPorClienteSinCoincidenciasDevuelveListaVacia; eliminarBorraElExpedientePropio; eliminarExpedienteAjenoLanzaResourceNotFoundYNoBorra; eliminarExpedienteConDocumentosLanzaConflictoYNoBorra | 11 / 0 / 0 / 0 | 2026-11-27T17:03:24Z |
| [LegalRecordGenerationServiceTest](src/test/java/pe/edu/upc/legalai/LegalRecordGenerationServiceTest.java) | generateDraftFromOwnedCaseAndInstructions; preserveManualText; rejectForeignOrUnprocessedDocumentBeforeCallingProvider; summarizeOnlyTheSelectedDocument | Sin reporte encontrado | — |
| [RAGAuditServiceTest](src/test/java/pe/edu/upc/legalai/RAGAuditServiceTest.java) | registrarConConsultaExitosaIncluyeResultSuccessEnLosDetalles; registrarConConsultaFallidaIncluyeResultFailedEnLosDetalles | 2 / 0 / 0 / 0 | 2026-11-27T17:03:24Z |
| [RolServiceImplTest](src/test/java/pe/edu/upc/legalai/RolServiceImplTest.java) | listarMapeaTodosLosRolesDelRepositorio; listarSinRolesDevuelveListaVacia; buscarPorIdDevuelveLosDatosDelRol; buscarPorIdInexistenteLanzaResourceNotFound; buscarPorIdNoPositivoLanzaBadRequest; actualizarCambiaNombreYDescripcionDeUnRolSinUsuarios; actualizarConNombreDuplicadoLanzaConflictoYNoGuarda; actualizarRenombrandoUnRolFundamentalLanzaConflicto; actualizarRolInexistenteLanzaResourceNotFound; eliminarBorraUnRolSinUsuarios; eliminarRolConUsuariosLanzaConflictoYNoBorra; eliminarRolFundamentalLanzaConflicto; eliminarRolInexistenteLanzaResourceNotFound | 13 / 0 / 0 / 0 | 2026-11-27T17:03:24Z |
| [SemanticSearchControllerTest](src/test/java/pe/edu/upc/legalai/SemanticSearchControllerTest.java) | buscarEnDocumentoDevuelveLosFragmentosHU101; buscarEnExpedienteDelegaEnElServicioHU101; consultaVaciaSeRechazaSinLlamarAlServicio; topKFueraDeRangoSeRechaza; documentoAjenoDevuelve404 | 5 / 0 / 0 / 0 | 2026-11-27T17:03:24Z |
| [SesionChatServiceImplTest](src/test/java/pe/edu/upc/legalai/SesionChatServiceImplTest.java) | registrarDelegaEnChatServiceYMapeaElUsuarioAutenticado; listarPorExpedienteDelegaConElCaseIdYMapeaCadaSesion; listarPorUsuarioAutenticadoDelegaSinFiltroDeExpediente; buscarPorIdDelegaEnChatServiceObtener; actualizarConTituloEnBlancoUsaElTituloPorDefecto; actualizarConTituloValidoLoRecortaYEnvia; eliminarDelegaDirectamenteEnChatService | 7 / 0 / 0 / 0 | 2026-11-27T17:03:24Z |
| [SummariesServiceImplTest](src/test/java/pe/edu/upc/legalai/SummariesServiceImplTest.java) | registrarSinDocumentIdNiCaseIdLanzaBadRequest; registrarConDocumentoAjenoLanzaResourceNotFound; registrarConExpedienteAjenoLanzaResourceNotFound; registrarConDocumentoQueNoPerteneceAlExpedienteLanzaBadRequest; registrarSoloConCaseIdCreaElResumenYAudita; registrarSoloConDocumentIdCreaElResumen; listarPorUsuarioAutenticadoExcluyeResumenesSinRelacionesPropias; buscarPorIdConIdInvalidoLanzaBadRequest; buscarPorIdInexistenteLanzaResourceNotFound; buscarPorIdConExpedienteDeOtroDuenoLanzaResourceNotFound; actualizarModificaLosDatosYRegistraAuditoria; eliminarBorraElResumenPropioYRegistraAuditoria | 12 / 0 / 0 / 0 | 2026-11-27T17:03:24Z |
| [UsuarioServiceImplTest](src/test/java/pe/edu/upc/legalai/UsuarioServiceImplTest.java) | obtenerUsuarioAutenticadoSinAuthenticationLanzaUnauthorized; obtenerUsuarioAutenticadoNoAutenticadoLanzaUnauthorized; obtenerUsuarioAutenticadoAnonimoLanzaUnauthorized; obtenerUsuarioAutenticadoSinRegistroEnBdLanzaUnauthorized; obtenerUsuarioAutenticadoConEstadoInactivoLanzaUnauthorized; obtenerUsuarioAutenticadoActivoDevuelveElUsuario; obtenerPerfilAutenticadoMapeaElUsuarioAlDto | 7 / 0 / 0 / 0 | 2026-11-27T17:03:24Z |

Totales de reportes existentes: 22 clases, 177 pruebas, 0 fallos, 0 errores, 0 omitidas. Métodos @Test encontrados en fuentes actuales: 181. Estos conjuntos no son idénticos: LegalRecordGenerationServiceTest tiene fuente actual y no reporte correspondiente.

Alcance de prueba: Mockito simula repositorios y proveedor IA; MockMvc de controladores no implica por sí solo cadena de seguridad real. CorsSecurityTest sí configura seguridad para el escenario CORS, con servicios simulados. No se identificaron pruebas de integración con PostgreSQL/pgvector real, Testcontainers, evidencia de generación real Gemini ni ejecución contra Railway. Las pruebas de Specification que solo capturan/delegan argumentos no demuestran el SQL generado. La prueba de generación actual usa IAService mock; sus textos esperados son fixtures.

Evidencia documental anterior adicional: docs/MIGRACION_USERS_ACTIVE.md declara 12 pruebas AuthServiceImplTest/UsuarioServiceImplTest exitosas el 27/10/2026. docs/USUARIOS_ROLES_CITACIONES_IA.md declara package con pruebas omitidas el 23/10/2026. No deben sumarse como ejecuciones de esta auditoría ni equipararse a cobertura end-to-end.

### G. Versiones observadas en artefactos locales, no producción

El JAR ya presente en target puede ser anterior a HEAD. Su contenido informa versiones empaquetadas, no garantiza las que resolvería hoy el POM actual ni las desplegadas. No se ejecutó el JAR ni se reconstruyó.

| Artefacto local | Versión exacta observada / evidencia |
|---|---|
| JAR empaquetado | BOOT-INF/lib/hibernate-core-7.4.5.Final.jar |
| JAR empaquetado | BOOT-INF/lib/jackson-databind-2.21.5.jar |
| JAR empaquetado | BOOT-INF/lib/jackson-databind-3.1.5.jar |
| JAR empaquetado | BOOT-INF/lib/modelmapper-3.2.6.jar |
| JAR empaquetado | BOOT-INF/lib/pdfbox-3.0.8.jar |
| JAR empaquetado | BOOT-INF/lib/pdfbox-io-3.0.8.jar |
| JAR empaquetado | BOOT-INF/lib/postgresql-42.7.13.jar |
| JAR empaquetado | BOOT-INF/lib/reactor-netty-http-1.3.7.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-autoconfigure-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-data-commons-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-data-jpa-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-hibernate-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-http-codec-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-http-converter-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-jackson-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-jarmode-tools-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-jdbc-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-jpa-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-netty-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-persistence-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-reactor-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-reactor-netty-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-security-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-servlet-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-sql-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-tomcat-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-transaction-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-validation-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-webflux-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-webmvc-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-boot-web-server-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-core-7.0.9.jar |
| JAR empaquetado | BOOT-INF/lib/spring-data-jpa-4.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/springdoc-openapi-starter-webmvc-ui-3.0.3.jar |
| JAR empaquetado | BOOT-INF/lib/spring-dotenv-4.0.0.jar |
| JAR empaquetado | BOOT-INF/lib/spring-security-core-7.1.1.jar |
| JAR empaquetado | BOOT-INF/lib/spring-webflux-7.0.9.jar |
| JAR empaquetado | BOOT-INF/lib/spring-webmvc-7.0.9.jar |
| JAR empaquetado | BOOT-INF/lib/tomcat-embed-core-11.0.24.jar |
| Classpath de reporte local | Lombok 1.18.46; Hibernate Validator 9.1.3.Final; JUnit Jupiter 6.0.3; Mockito Core 5.23.0; Spring Test 7.0.9 |
| Reporte local: java.version | 21.0.12.1 |
| Reporte local: java.runtime.version | 21.0.12.1+1-LTS |
| Reporte local: java.vendor | Microsoft |
| Fecha de modificación del JAR (UTC, no prueba de build) | 2026-11-27T17:03:27Z |
| SHA-256 del JAR local | 86D8AA97903BA234C618B1E9CED8BA8B86216BF38B7617F0C7A62225BCC944C2 |

### H. Ejemplos JSON derivados de contratos reales

Todos los ejemplos de esta sección son **ilustrativos**, con identificadores, fechas y textos ficticios; no se obtuvieron de HTTP, PostgreSQL ni Gemini. Los IDs deben sustituirse por recursos propios existentes en staging. El inventario B identifica el DTO de cada ruta y C enumera todos sus campos. Las respuestas de error siguen ErrorResponse: timestamp, status, error, message y path.

#### Resumen: generación frente a registro manual

POST /api/summaries, JWT de propietario. Request SummariesRequestDTO, omitiendo content para generación:

~~~json
{
  "documentId": 5,
  "summaryType": "Ejecutivo"
}
~~~

Respuesta ilustrativa 201, SummariesResponseDTO:

~~~json
{
  "summaryId": 10,
  "documentId": 5,
  "caseId": 1,
  "generatedByUserId": 7,
  "summaryType": "Ejecutivo",
  "content": "Texto ilustrativo; no es una respuesta obtenida de Gemini.",
  "createdAt": "2026-11-29T10:00:00"
}
~~~

El caseId de la respuesta depende de la asociación persistida por el servicio. Para registrar contenido manual se envía content no vacío. PUT /api/summaries/{id} necesita content y usa validación RecordUpdate; no llama a generación.

#### Borrador: generación desde expediente e instrucciones

POST /api/drafts, JWT de propietario, DraftsRequestDTO:

~~~json
{
  "caseId": 1,
  "title": "Solicitud de revisión",
  "draftType": "Solicitud",
  "prompt": "Organiza los antecedentes conocidos e identifica información faltante.",
  "status": "DRAFT"
}
~~~

Respuesta ilustrativa 201, DraftsResponseDTO:

~~~json
{
  "draftId": 20,
  "caseId": 1,
  "createdByUserId": 7,
  "title": "Solicitud de revisión",
  "prompt": "Organiza los antecedentes conocidos e identifica información faltante.",
  "content": "Texto ilustrativo de un borrador pendiente de revisión.",
  "status": "DRAFT",
  "createdAt": "2026-11-29T10:00:00",
  "updatedAt": "2026-11-29T10:00:00"
}
~~~

draftType es una entrada de generación; no aparece como campo de DraftsResponseDTO. status es String sujeto a validaciones, no un enum de dominio en ese DTO. El ejemplo DRAFT no demuestra un catálogo oficial de estados.

#### Chat y citaciones

POST /api/chat/sessions, ChatCreateSessionRequestDTO:

~~~json
{
  "caseId": 1,
  "documentId": 5,
  "title": "Análisis documental de prueba"
}
~~~

Para alcance de expediente, omitir documentId; enviarlo explícitamente null es rechazado por JsonSetter. POST /api/chat/sessions/12/messages, ChatSendMessageRequestDTO:

~~~json
{
  "content": "¿Qué obligaciones constan en el documento?",
  "clientMessageId": "tb2-demo-001"
}
~~~

El cliente no envía role, owner ni historial arbitrario. Respuesta: ChatMessageResponseDTO con sessionId, userMessage, assistantMessage, provider, model, retrievedChunks, sourcesType y sources. Los mensajes contienen messageId, role, content, createdAt y metadatos. Ejemplo de un elemento RAGSourceDTO dentro de sources:

~~~json
{
  "reference": "F1",
  "documentId": 5,
  "documentName": "contrato-demo.pdf",
  "chunkId": 30,
  "chunkIndex": 0,
  "excerpt": "Fragmento ficticio para ilustrar el contrato.",
  "distance": 0.2,
  "charStart": 0,
  "charEnd": 50
}
~~~

Este objeto aislado no representa la respuesta completa del turno. GET /api/chat/sessions/12/messages/102/citations devuelve una lista CitacionIAResponseDTO; ejemplo ilustrativo 200:

~~~json
[
  {
    "citationId": 1,
    "messageId": 102,
    "documentId": 5,
    "chunkId": 30,
    "relevanceScore": 0.8
  }
]
~~~

Una respuesta sin contexto puede no llamar a Gemini y devolver cero fuentes. No interpretar model configurado como model observado: ChatMessageResponseDTO conserva el modelo que devolvió el servicio en el flujo, incluido fallback.

#### HU-068: expedientes filtrados

GET /api/clients/1/cases/filter?status=OPEN&openedFrom=2026-10-01&openedTo=2026-10-31, JWT del dueño, sin body. Respuesta ilustrativa 200:

~~~json
[
  {
    "caseId": 1,
    "clientId": 1,
    "title": "Expediente de demostración",
    "description": "Información ficticia",
    "status": "OPEN",
    "openedAt": "2026-10-15",
    "closedAt": null,
    "createdAt": "2026-10-15T09:00:00",
    "updatedAt": "2026-10-15T09:00:00"
  }
]
~~~

Sin coincidencias, lista vacía. Para status solo se aceptan valores del enum EstadoExpediente; comprobar catálogo en el archivo enlazado antes de preparar otros ejemplos.

#### HU-070: auditoría paginada

GET /api/audit-logs/advanced-search?action=CREATE_CASE&entityType=Expediente&page=0&size=20, JWT ADMIN, sin body. El retorno es Page<AuditLogResponseDTO>. Ejemplo ilustrativo **del elemento**, no del envoltorio de paginación:

~~~json
{
  "logId": 100,
  "userId": 7,
  "userFullName": "Usuario de demostración",
  "userEmail": "demo@example.invalid",
  "action": "CREATE_CASE",
  "entityType": "Expediente",
  "entityId": 1,
  "details": "Expediente de demostración",
  "createdAt": "2026-11-29T10:00:00"
}
~~~

El envoltorio JSON de Page debe capturarse del runtime/OpenAPI; no se inventa una estructura estable de paginación a partir del DTO de elementos. Ejemplo de error ilustrativo 400 con un solo filtro:

~~~json
{
  "timestamp": "2026-11-29T10:00:00",
  "status": 400,
  "error": "Bad Request",
  "message": "Proporcione al menos dos filtros entre userId, action, entityType, from y to",
  "path": "/api/audit-logs/advanced-search"
}
~~~

#### Búsqueda semántica y operaciones PDF

POST /api/documents/5/search o /api/cases/1/search usa SemanticSearchRequestDTO:

~~~json
{
  "query": "Obligaciones del contrato",
  "topK": 5
}
~~~

La respuesta es lista SemanticSearchResultDTO, no una respuesta redactada por IA. POST /api/cases/1/documents/upload usa multipart, no JSON: parte file con PDF y category opcional. POST /api/documents/5/process, /prepare y /chunks no requieren JSON; POST /api/documents/5/embeddings acepta force como query con default false. GET /download devuelve bytes PDF, no DTO JSON.

#### Diferencia con fixtures de pruebas

LegalRecordGenerationServiceTest usa respuestas simuladas como “Propuesta de escrito” y “Resumen del documento” en IAResponseDTO. Son fixtures unitarios que comprueban llamada y asignación de content, no salidas del proveedor ni respuestas HTTP. El reporte de esa clase no está presente. No se ha presentado ningún JSON de esta sección como captura de una prueba ejecutada.

## Cierre de auditoría: información verificada, pendientes y consistencia

### Información verificada en repositorio y artefactos locales

- HEAD, rama local, origin, referencias locales, autores literales, fechas de committer y archivos asociados a los commits de las tablas.
- Declaraciones de POM y wrapper; configuración base; presencia de un perfil local ignorado; versiones empaquetadas y runtime declarados en reportes locales, con sus límites de procedencia.
- 67 mappings HTTP actuales; clases, servicios, repositorios, entidades y DTO inventariados; seguridad HTTP y verificaciones de propiedad leídas en código.
- Implementación de extracción PDF, fragmentación, embeddings, SQL pgvector, chat RAG, persistencia de fuentes y generación condicional de resúmenes/borradores.
- Rutas actuales y validaciones de HU-068 y HU-070; consultas históricas HU-063/HU-069 ausentes en HEAD; falta de correspondencia comprobable de HU-062.
- 22 reportes preexistentes, 177 pruebas reportadas, cero fallos, cero errores y cero omitidas. No certifican HEAD ni producción.
- No hay en el árbol versionado configuración de Railway ni automatización de las migraciones que permita certificar despliegue actual.

### Información pendiente de confirmar

1. Catálogo oficial de 70 historias con títulos, criterios de aceptación y correspondencia exacta número–funcionalidad. Confirmar especialmente HU-003–008, HU-042/HU-062 y propósito académico de las consultas históricas.
2. Sprint backlog, fechas de inicio/cierre y asignación aprobada de HU y commits a Sprint 3 y Sprint 4.
3. Rama y SHA realmente desplegados, proyecto/servicio/environment Railway, build/start efectivos, versión JDK, imagen y versión exacta PostgreSQL/pgvector, estado final del deployment y fecha.
4. Variables presentes (solo nombres/estado, sin valores secretos), perfil activo, URL JDBC/SSL, puerto, dominio y CORS efectivos.
5. Esquema remoto, extensión vector instalada, dimensión y modelo de embeddings almacenados, aplicación de migraciones y estado de índices de chat.
6. Volumen persistente, ruta montada, permisos, política de respaldo y recuperación conjunta de BD/PDF.
7. Disponibilidad y cuota de modelos Gemini; respuestas reales generadas desde esta versión y comportamiento ante fallos del proveedor.
8. Resultados de pruebas del commit actual, integración PostgreSQL/pgvector, HTTP de HU-070 y validación de parámetros ausentes de HU-068.
9. Equivalencia entre alias Git y personas del equipo; evidencia de reviews, aprobación y contribuciones no registradas en Git.
10. Frontend, integración desde Render y contenido del Drive enlazado, que quedan fuera de la revisión local.

### Capturas pendientes para Swagger y aplicación

La siguiente lista se prepara para ambos Sprint Reviews. **La columna de sprint queda pendiente en todos los casos** hasta recibir asignación formal; después debe seleccionarse para cada sprint el subconjunto respaldado por su backlog. Esta auditoría no obtiene las capturas ni ejecuta las operaciones. Los escenarios de escritura se prepararán en staging/local aislado, no contra producción.

| Evidencia manual | HU vinculada o pendiente | Captura en Swagger/API | Captura en aplicación | Condición y alcance |
|---|---|---|---|---|
| Versión y despliegue | 4.1 | OpenAPI público, URL y fecha; SHA por evidencia de deployment | Pantalla conectada al entorno identificado | Railway: build/start, rama, commit, SUCCESS y volumen, ocultando secretos |
| CORS | P | Preflight permitido y origen no autorizado; headers | DevTools desde Render con origen y resultado | No confundir OPTIONS 200 con endpoint funcional autenticado |
| Login y perfil | HU individual P | Login en staging y GET me 200; ausencia de JWT 401 | Sesión autenticada y perfil | Ocultar token, contraseña y datos personales |
| Roles y usuarios | HU-009–011; restantes P | GET ADMIN 200 y USER 403; restricciones de roles/usuarios | Administración y mensajes de conflicto | Escrituras solo sobre fixtures autorizados |
| Clientes y expedientes | HU-012, HU-021; restantes P | Registro 201, GET propio, ajeno 404, eliminación con dependencias 409 | Formularios y listado con recurso propio | No eliminar expedientes reales |
| Upload y metadatos | HU-022, HU-025, HU-026 | Multipart 201, categoría editada, límite de tamaño, rechazo de acceso ajeno | Documento cargado y estado | PDF ficticio; modificaciones/eliminación solo staging |
| PDF y preparación | HU-027–029, HU-058 | process, text, prepare, preparation, chunks y download | Texto extraído, progreso/estado y descarga | PDF con texto y escaneado sin texto; mostrar ERROR cuando corresponde |
| Embeddings/búsqueda | HU académica P; HU-101 técnica | embeddings y search con IDs propios; resultado y topK inválido | Resultados semánticos | Requiere pgvector/Gemini; generar embeddings escribe |
| Chat RAG | HU-051 documental; otras P | Crear sesión, enviar mensaje, historial; sources/model | Pregunta, respuesta y fuentes | Capturar contexto suficiente y caso sin contexto; no exponer datos privados |
| Citaciones | HU-052 documental | GET citations del ASSISTANT y acceso ajeno 404 | Panel de fuentes/documento | No rotular como jurisprudencia verificada |
| Resúmenes | HU específica P | POST sin content y respuesta 201; GET persistido | Generación y contenido guardado | Mostrar solicitud omitida de content para distinguir de CRUD |
| Borradores | HU-044–046 para consulta/edición/baja; generación P | POST sin content con draftType/prompt; GET/PUT propios | Generación, edición y persistencia | Prueba real de proveedor en staging; revisión humana del texto |
| Conteos | HU-061 y rótulo HU-042 | Conteo con fixtures conocidos, incluido cero | Indicador/listado si existe UI | No asociar a HU-062 sin catálogo |
| Consultas 064/065 | HU-064/065 | Filtros completos, fechas límite, vacío y rango invertido | Formularios/listados si están implementados | Comparar fixtures por dueño y fecha |
| Consultas 066/067 | HU-066/067 | Estados, fechas, propietario y ADMIN para pendientes | Filtros visibles | Aclarar que pendiente es de procesamiento |
| Consulta 068 | HU-068 | Ruta exacta /clients/{id}/cases/filter, 200/vacío, 400 rango, 404 ajeno | Cliente y filtro de expedientes | Capturar parámetros requeridos; probar omisiones en staging por posible 500 |
| Consulta 070 | HU-070 | /audit-logs/advanced-search con dos filtros y página; un filtro 400; USER 403 | Pantalla de auditoría si existe | Fechas LocalDate; orden createdAt/logId DESC y cero resultados |
| Consultas ausentes | HU-063/069; HU-062 P | Inventario OpenAPI de versión actual para acreditar ausencia | No simular pantalla funcional | Resolver implementación/especificación antes de reclamar cobertura |
| Pruebas automatizadas | Transversal | Reporte de ejecución del SHA finalmente entregado | No aplica | Registrar comando, entorno, conteos, fecha y artefacto; separar mocks/integración |

Para cada captura: identificador de evidencia, HU, sprint confirmado, entorno, fecha/hora y zona, SHA, precondiciones, petición, resultado esperado y resultado observado. Las capturas de Swagger y aplicación deben pertenecer a la misma versión y entorno o explicitar la diferencia.

### Contradicciones y divergencias encontradas

| Tema | Evidencias contrapuestas o insuficientes | Conclusión documental |
|---|---|---|
| 70 HU y sprints | Documentos locales solo agrupan algunas HU; comentarios y commits cubren un subconjunto | No se puede certificar el backlog completo ni distribuir Sprint 3/4 |
| HU-062 vs HU-042 | Consulta document-count rotulada HU-42 en repositorio y commit | No renumerar por inferencia; pedir catálogo oficial |
| HU-063/HU-069 | Commit 0025221 añade rutas y métodos; HEAD no los contiene | Evidencia histórica, no endpoints vigentes; no afirmar eliminación o causa sin análisis de integración adicional |
| HU-068 | Listado /clients/{id}/cases y filtro /clients/{id}/cases/filter son distintos | Solo la segunda ruta implementa filtro combinado |
| HU-070 | Ruta base y advanced-search tienen tipos de fecha y requisitos distintos | No documentar LocalDateTime o filtros libres como contrato de advanced-search |
| Parámetros HTTP y errores | HU-068 exige query params; handler global no trata MissingServletRequestParameterException explícitamente | Posible 500 ante ausencia; 400 para omisión debe comprobarse, no presumirse |
| Resúmenes y borradores | Implementación CRUD anterior frente a generación añadida en 8e38f22 | En HEAD hay generación real condicional; JAR/reportes anteriores no la validan |
| Alcance generativo de borradores | Prompt y metadatos de expediente, sin recuperación de todos sus documentos | No presentar borradores como RAG sobre todos los PDF |
| Resumen de expediente | Hasta 24000 caracteres de texto; puede haber documentos sin texto y contexto parcial | No prometer lectura íntegra del expediente ni resumen exhaustivo |
| Chat IA | Respuesta fija si no hay fragmentos; llamada Gemini solo cuando hay contexto | Una respuesta 200 no demuestra necesariamente generación por proveedor |
| Citaciones | Referencias de fragmentos con score, no validación legal | No denominar citas jurídicas verificadas ni probabilidad de confianza |
| Embeddings | Dimensión configurable frente a vector(768) del SQL; modelo restringido | Cambiar variables sin migración compatible no basta |
| “Pendiente de revisión” | Estados UPLOADED, PROCESSING, ERROR | No representa aprobación o revisión jurídica humana |
| Seguridad y roles | ADMIN/USER y ownership; “abogado” en nombre de parámetro | No inventar rol ABOGADO ni acceso universal ADMIN |
| Configuración local y producción | Perfil local predeterminado; archivo local ignorado con valores explícitos | No trasladar credenciales locales ni afirmar configuración efectiva de Railway |
| Migraciones automáticas | Scripts manuales y ddl-auto=update; sin Flyway/Liquibase | Hibernate no prueba aplicación de extensión, índices ni políticas de FK |
| Retención documental | Migración permite SET NULL de documento en citas; servicio puede bloquear borrado por dependencias | Distinguir política de BD de reglas actuales de API; documento null no implica bug por sí solo |
| README y despliegue | URL e instrucciones CORS, sin resultado de deployment ni peticiones archivadas | Estado productivo no verificado |
| Docs de octubre | USUARIOS_ROLES_CITACIONES_IA.md menciona conflictos de merge en properties y ausencia de pruebas en esa tarea | Observaciones históricas: archivo actual no contiene esos marcadores; hoy existen tests/reportes |
| Migración users.active | Documento anuncia ejecución local y conserva párrafos de planificación que dicen “no se ejecutó” | Interpretar por sección/fecha; no usar texto de planificación como resultado final |
| Guía histórica | GUIA_DEL_PROYECTO.md recuperada en 4d6c900 contiene entidades Greenhouse/Crop/Project | No es evidencia válida del dominio LegalAI; está ausente en árbol actual |
| Artefacto local vs HEAD | JAR modificado 27/11; generación integrada 29/11 | No equiparar JAR, reportes y fuente actual a una misma entrega |

### Limitaciones de la auditoría

La revisión es estática y local. No inspecciona el estado remoto de GitHub, el dashboard Railway, el servidor PostgreSQL, el contenido externo de Drive ni el frontend. No realiza llamadas a Swagger/OpenAPI ni a Gemini. Las URLs y modelos se reportan como valores documentados/configurados, no como servicios disponibles.

Los archivos ignorados y reportes locales no tienen necesariamente trazabilidad Git; fechas de modificación de filesystem no certifican ejecución. No se verificó integridad histórica de todos los artefactos ni vínculo de cada reporte con un SHA. La ausencia de una prueba o especificación en los archivos examinados no demuestra su inexistencia fuera del repositorio.

No se certifica cobertura completa, cumplimiento de criterios de aceptación, ausencia de vulnerabilidades, rendimiento de consultas, exactitud jurídica de respuestas ni reproducibilidad integral del despliegue. La arquitectura y los contratos aquí documentados describen el código leído; su validación operativa requiere evidencias adicionales.

Único entregable escrito: EVIDENCIAS_TB2_BACKEND.md. Sin cambios de código, migraciones, base de datos, configuración productiva o Railway; sin commits ni push.