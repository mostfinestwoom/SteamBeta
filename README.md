# SteamBeta

**Prototipo de una comunidad universitaria de escritorio**, con estética corporativa inspirada en
*Lobotomy Corporation*. Los estudiantes comparten dudas, responden, votan y organizan sus propios grupos.

![Intro de SteamBeta](docs/img/intro.png)

> **Fase prototipo.** SteamBeta es la idea llevada a algo que funciona, no el producto final. Sirvió para
> validar el recorrido, las reglas y el modelo de datos. El proyecto continuará en C#.

| Comunidad | Informe de la jornada |
| --- | --- |
| ![Comunidad](docs/img/comunidad.png) | ![Informe](docs/img/informe.png) |
| **Editor de credencial** | **Acceso** |
| ![Credencial](docs/img/credencial.png) | ![Acceso](docs/img/acceso.png) |

## Qué hace

- **Cuentas:** registro sin matrícula, perfil editable, cambio de contraseña y avatar dibujado por código.
- **Comunidades:** crear, unirse, salir, abrir o cerrar; roles de miembro, moderador y administrador.
- **Conversación:** publicaciones, comentarios, votos, etiquetas, búsqueda y orden por fecha o puntuación.
- **Moderación:** reportes, ocultación de contenido, suspensiones y registro de cada decisión.
- **Informe de la jornada:** cada publicación o comentario visible de hoy suma a la cuota de la comunidad
  (una por integrante, mínimo 5). El nivel de cada persona (I a V) sale de los votos útiles netos recibidos allí.
- **Biblioteca académica:** módulo opcional con materias, actividades y progreso.

## Cómo está hecho

```text
Cliente JavaFX  --HTTP + sesión + CSRF-->  Spring Boot  --funciones SQL-->  PostgreSQL
```

| Pieza | Tecnología | Dónde |
| --- | --- | --- |
| Cliente de escritorio | Java 21, JavaFX 21 | [src](src/main/java/com/example/steambeta/client) |
| API REST | Spring Boot, Spring Security | [backend](backend/README.md) |
| Datos | PostgreSQL 18, migraciones Flyway V1 a V12 | [migraciones](backend/src/main/resources/db/migration) |

Decisiones que conviene conocer:

- El cliente nunca toca la base de datos. El usuario de base del servidor tampoco escribe en las tablas de
  comunidad: solo ejecuta funciones que comprueban permisos en la misma transacción.
- Una comunidad siempre conserva un administrador, incluso si dos salen a la vez. Si sale la última persona, se archiva.
- Los niveles se calculan por comunidad. Un total global revelaría actividad en grupos privados.
- La intro y los avatares son formas vectoriales en código ([Intro.java](src/main/java/com/example/steambeta/client/Intro.java),
  [Avatar.java](src/main/java/com/example/steambeta/client/Avatar.java)), sin imágenes externas.

## Pruebas

```powershell
.\mvnw.cmd test
# Backend sobre un PostgreSQL desechable, sin Docker:
.\backend\scripts\verify-postgres.ps1
# Interfaz completa, sin ventanas y con backend real aislado:
.\mvnw.cmd -Pui-it verify
```

Última ejecución (26 de diciembre de 2026): 41 pruebas de backend, 5 de cliente y 20 de interfaz, sin fallos.
Con Docker también funciona `.\mvnw.cmd -f backend/pom.xml verify`. Nunca se usan datos reales como prueba.

## Límites del prototipo

- Funciona en local: no hay servidor público ni versión web.
- No hay recuperación de contraseña, y cambiarla no cierra las demás sesiones abiertas.
- No hay límite de intentos de acceso ni de registros; es imprescindible antes de publicarlo en internet.
- La lista de comunidades abiertas muestra hasta 50, y el ejecutable no está firmado.

## Instalación

### Requisitos

- JDK 21, con JAVA_HOME configurado y su carpeta bin en PATH.
- PostgreSQL 18 y una base propia llamada steam_academico.
- Acceso a Maven Central para la primera descarga. Se incluye Maven Wrapper 3.8.5;
  no hace falta instalar Maven ni descargar un JDK dentro del repositorio.
- PowerShell para los scripts Windows. Docker para Testcontainers, o los binarios
  PostgreSQL locales para el script de pruebas desechables.

Clonar y entrar en la raíz:

```powershell
git clone https://github.com/mostfinestwoom/SteamBeta.git
cd SteamBeta
java -version
.\mvnw.cmd -v
```

En Linux/macOS usar `./mvnw` en lugar de `mvnw.cmd`; el cliente usa JavaFX y requiere
un escritorio gráfico. Los scripts .ps1 de DPAPI y PostgreSQL nativo son específicos
de Windows. Los comandos Maven y las variables de entorno no dependen de DPAPI.

### Base de datos y credenciales propias

Un administrador crea una base vacía y los cinco roles descritos en
[backend/README.md](backend/README.md#configuración-y-otra-máquina). Runtime y
migraciones usan identidades separadas. No conceder al runtime propiedad,
SUPERUSER, BYPASSRLS ni membresía del migrador o del rol académico.

Definir las variables siguientes en una terminal local. Las contraseñas se
introducen mediante un prompt oculto, sin escribirlas en el historial:

```powershell
function Set-LocalSecret([string]$Name) {
    $secret = Read-Host $Name -AsSecureString
    try {
        [Environment]::SetEnvironmentVariable($Name,
            [Net.NetworkCredential]::new('', $secret).Password, 'Process')
    } finally { $secret.Dispose() }
}
$env:REPLICA_DB_URL='jdbc:postgresql://localhost:5432/steam_academico'
$env:REPLICA_DB_USER='replica_runtime'
Set-LocalSecret REPLICA_DB_PASSWORD
$env:REPLICA_MIGRATION_USER='replica_migrator'
Set-LocalSecret REPLICA_MIGRATION_PASSWORD
```

Ejecutar primero [preflight.sql](backend/scripts/preflight.sql) con una conexión
administrativa propia. Si hay un esquema previo sin historial Flyway o conflictos,
preservar los datos y detenerse. No usar clean, drop ni baseline automático.

```powershell
.\mvnw.cmd -f backend/pom.xml spring-boot:run '-Dspring-boot.run.profiles=migration'
```

Migration es opt-in y termina tras aplicar V1 a V12. El historial queda en replica_meta.
Las migraciones aplicadas no se modifican: cada cambio de esquema es una nueva.
El nombre del login debe ser un identificador PostgreSQL simple en minúsculas.

### Demostración opcional

Los datos demo no están en las migraciones. Usan dos universidades ficticias y
tres cuentas: demo.alba, demo.bruno y demo.celia. La carga explícita es repetible,
compara los datos existentes y revierte todo ante un conflicto.

En Windows, con las variables de BD anteriores todavía presentes:

```powershell
.\backend\scripts\demo-credentials.ps1 -Prepare
.\backend\scripts\start-local.ps1 -Mode Demo
```

El archivo generado queda cifrado con DPAPI en el perfil del usuario, fuera del
repositorio. Para pegar la contraseña en JavaFX sin imprimirla:

```powershell
.\backend\scripts\demo-credentials.ps1 -CopyPasswordFor demo.alba
# Pegar en el campo Contraseña y después limpiar el portapapeles:
Set-Clipboard -Value ''
```

Alternativa sin DPAPI: configurar las variables REPLICA_DEMO_ALBA_PASSWORD,
REPLICA_DEMO_BRUNO_PASSWORD y REPLICA_DEMO_CELIA_PASSWORD con contraseñas propias
de al menos 12 caracteres, y ejecutar Maven con `-Dspring-boot.run.profiles=demo`.
Conservar esas mismas contraseñas para repetir la carga; no compartirlas por Git.

### Ejecutar servidor y cliente

Retirar las variables administrativas de la terminal que atenderá HTTP:

```powershell
Remove-Item Env:REPLICA_MIGRATION_USER,Env:REPLICA_MIGRATION_PASSWORD -ErrorAction SilentlyContinue
# El script Demo limpia los secretos al terminar; reintroducir solo el de runtime.
Set-LocalSecret REPLICA_DB_PASSWORD
.\mvnw.cmd -f backend/pom.xml spring-boot:run '-Dspring-boot.run.profiles=local'
```

En otra terminal con JDK 21, desde la raíz:

```powershell
.\mvnw.cmd javafx:run
```

El servidor local escucha 127.0.0.1:8080 y permanece activo. El cliente usa
http://localhost:8080; REPLICA_API_URL permite cambiar su URL. No necesita JDBC.
El perfil local desactiva Secure únicamente para HTTP local; fuera de él se
requiere HTTPS. Las sesiones/cookies del cliente no se guardan en disco.

En IntelliJ importar pom.xml y backend/pom.xml como proyectos Maven separados y
seleccionar el JDK 21 propio para el proyecto y Maven Runner. Crear configuraciones
locales con Store as project file desmarcado; las configuraciones personales no
se distribuyen. Los scripts start-local.ps1 y start-client.ps1 son alternativas
Windows; detalles, variables y contratos REST en [backend/README.md](backend/README.md).

### Ejecutable portable para Windows

```powershell
.\scripts\package-client.ps1
```

Genera `dist\SteamBeta-portable.zip`; al descomprimirlo, `SteamBeta.exe` abre sin instalar Java.
Es solo el cliente: el backend debe estar encendido. Usa `http://127.0.0.1:8080` por defecto;
para otro servidor, añade `-ApiUrl https://servidor.example`. No está firmado, así que Windows
puede avisar de un editor desconocido.

## Créditos y uso

Creado por Liang Zuñiga. La estética y el lema de la intro se inspiran en *Lobotomy Corporation*, de Project Moon;
este proyecto no está afiliado a Project Moon ni usa sus recursos. Todavía no se ha elegido una licencia.
La documentación de cada fase se conserva en [docs/historial](docs/historial/README.md).
