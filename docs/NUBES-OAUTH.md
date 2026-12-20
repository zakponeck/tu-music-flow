# Nubes OAuth — Tu Music Flow v1.5.0

Solo lectura. La app nunca pide la contraseña de tu cuenta: el inicio de
sesión ocurre en la página oficial de cada proveedor y la app guarda solo
tokens OAuth cifrados con Android Keystore en el teléfono. Sin Spotify.

Paquete Android: `com.zakponeck.tumusicflow`
Huella SHA-1 de la firma consistente:
`B7:B4:4E:A1:14:84:B5:E2:C7:0A:EE:43:AA:A3:15:8C:72:5A:0D:24`

## Google Drive (sin pegar ID en la app)

Google Identity Services oficial, alcance `drive.readonly`.

1. Google Cloud Console: crea proyecto y activa **Google Drive API**.
2. Pantalla de consentimiento OAuth externa; agrega tu correo como usuario
   de prueba mientras la app esté en pruebas.
3. Credenciales → ID de cliente OAuth → **Android**: paquete de arriba y
   huella SHA-1 de arriba.
4. En Tu Music Flow: ☰ → Nubes → Google Drive → Iniciar sesión oficial.

## Dropbox (PKCE, sin secreto)

1. dropbox.com/developers/apps → Create app → Scoped access → Full Dropbox.
2. Permissions: `files.metadata.read`, `files.content.read`. Submit.
3. Settings → Redirect URIs: `tumusicflow://oauth/dropbox`
4. Copia la **App key** en Nubes → Dropbox → ID público de tu app.
5. Iniciar sesión oficial.

## OneDrive (PKCE, sin secreto)

1. Microsoft Entra → Registros de aplicaciones → Nuevo registro (cuentas
   personales y organizativas).
2. Autenticación → Agregar plataforma **Android**: paquete de arriba y
   huella SHA-1 de arriba. Redirect resultante:
   `msauth://com.zakponeck.tumusicflow/t7ROoRSEteLHCu5DqqMVjHJaDSQ%3D`
3. Permisos API delegados Microsoft Graph: `Files.Read`, `offline_access`.
4. Copia el **ID de aplicación (cliente)** en Nubes → OneDrive → ID público.
5. Iniciar sesión oficial.

## Box

1. Box Developer Console → Create Platform App → Custom App →
   User Authentication (OAuth 2.0).
2. Configuration → OAuth 2.0 Redirect URI: `tumusicflow://oauth/box`
3. Application Scopes: Read all files and folders.
4. Copia **Client ID** en ID público. Box exige además el **Client Secret**
   de tu app para cambiar el código por token: guárdalo en “Secreto de tu
   app Box”; queda cifrado en el teléfono y nunca va al repositorio. No es
   tu contraseña de Box.
5. Iniciar sesión oficial.

## pCloud

1. docs.pcloud.com/my_apps → crea tu app.
2. Redirect URI: `tumusicflow://oauth/pcloud`
3. Copia el **Client ID** en ID público.
4. Iniciar sesión oficial. La región (US/EU) se guarda del regreso OAuth.

## WebDAV / Nextcloud

- **Nextcloud**: Nubes → WebDAV / Nextcloud → Iniciar sesión oficial →
  escribe `https://tu-servidor` → Nextcloud oficial. Se abre el Login Flow
  v2 oficial en tu navegador y la app recibe una contraseña de aplicación
  revocable; nunca tu contraseña principal.
- **WebDAV genérico**: URL WebDAV completa, usuario y contraseña de
  aplicación/token de tu proveedor (no la principal). Queda cifrada.

## MEGA

No incluido: MEGA no ofrece OAuth oficial para que terceros lean la
biblioteca sin contraseña; su SDK inicia sesión con correo y contraseña.
Por seguridad la app no pide esa contraseña. Alternativas: descargar al
teléfono o servir por WebDAV desde una computadora con MEGAcmd.

## Notas de reproducción

- Drive/OneDrive/Box: streaming con cabecera OAuth solo hacia ese proveedor.
- Dropbox/pCloud: enlace temporal al reproducir.
- WebDAV: streaming directo con la contraseña de aplicación guardada cifrada.
- Desconectar borra los tokens de ese proveedor en el teléfono.
