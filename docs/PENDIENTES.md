# Pendientes manuales

Lo que tienes que hacer tú: cuentas, consolas, secretos y pruebas en el teléfono que el código no
puede hacer. Marca cada punto con `[x]` cuando lo termines. Está en orden: cada bloque depende del
anterior.

## 1. Subida a Play internal testing (PR #101)

- [ ] **Clave de subida:** comprueba que el secreto `SIGNING_KEY` (subido en 2023) es la *upload key*
      que tiene registrada Play Console (*Test and release → Setup → App integrity → Upload key
      certificate*). El workflow imprime su SHA-1 en el paso "Check AAB signature": tiene que coincidir.
- [ ] **Cuenta de servicio:** la de `SERVICE_ACCOUNT_JSON` (también de 2023) debe seguir activa, tener
      habilitada la *Google Play Android Developer API* en su proyecto de Google Cloud y tener permiso
      de releases sobre la app en Play Console (*Users and permissions*).
- [ ] **Environment para los secretos:** crea un Environment `play-release` en GitHub (*Settings →
      Environments*), restringido a `master`, y pasa ahí `SIGNING_KEY`, `ALIAS`, `KEY_STORE_PASSWORD`,
      `KEY_PASSWORD` y `SERVICE_ACCOUNT_JSON`. Después pídeme que agregue `environment: play-release` al
      job. Es lo único que la revisión pidió antes de mergear.
- [ ] **Mergear el PR #101.**
- [ ] **Primera subida:** `gh workflow run play-internal.yml --ref master -f status=draft` (en `draft`
      por si la app nunca se publicó en Play: ahí Play rechaza `completed`). Termina el release en
      Play Console y agrega a los testers internos.
- [ ] **Decidir qué hacer con `release.yml`:** nunca corrió y está roto (busca `app-release.aab`,
      `versionCode` fijo en 2, sube a beta). Borrarlo o dejarlo usando el flujo nuevo.

## 2. Login con Google en el build de Play

- [ ] Registra en Google Cloud un cliente OAuth Android con el SHA-1 de **Play App Signing**
      (*App integrity → App signing key certificate*); de paso, también el de la upload key. Google
      vuelve a firmar el AAB al distribuirlo, así que sin esto el login falla en el build de Play
      aunque funcione en debug (ver `docs/GOOGLE_SSO_SETUP.md`, sección 4).

## 3. RevenueCat y suscripciones (`docs/plans/monetization.md`, "Store setup")

- [ ] **RevenueCat:** crea el proyecto y la app Android (package `com.meneses.budgethunter` + JSON de la
      cuenta de servicio de Google) y el entitlement `premium`.
- [ ] **Play Console:** crea la suscripción `premium` con planes base mensual y anual y prueba de 7
      días, y agrega license testers. Google solo deja crearla después de que haya un build con
      Billing en internal testing (el bloque 1).
- [ ] **RevenueCat:** importa los productos, asócialos a `premium` y crea el offering `default` con los
      paquetes mensual y anual.
- [ ] **Secreto `REVENUECAT_ANDROID_API_KEY`:** créalo en GitHub con la clave pública `goog_...` y ponla
      también en tu `local.properties`. Hoy no existe: los builds de release no pueden vender premium,
      y el workflow avisa con un warning.
- [ ] **Backend:** configura `REVENUECAT_SECRET_API_KEY`, `REVENUECAT_WEBHOOK_AUTHORIZATION` y la URL
      del webhook en RevenueCat (ver el DEPLOYMENT.md del backend).
- [ ] **Probar una compra** con un license tester desde el build de internal testing.

## 4. Lectura automática entre canales (PR #100)

- [ ] **Probar en el teléfono:** activa SMS y correo para Bancolombia, haz una compra y comprueba que
      aparece un solo gasto. Si algún correo tarda más de 15 min en llegar, queda como un gasto aparte:
      avísame si pasa.
- [ ] **Mergear el PR #100.**

## 5. Antes del lanzamiento público (`docs/plans/monetization.md`, "Before release")

- [ ] **Formularios de Play:** *Permissions Declaration Form* para los permisos de SMS (gestión de dinero
      por SMS) y *Data safety*, alineado con la política de privacidad.
- [x] **Backend en producción:** política de privacidad (`/privacidad`) y borrado de cuenta web
      (`/eliminar-cuenta`), desplegados antes de poner la URL en la ficha de Play. Ya están desplegados
      (comprobado el 2026-11-30: las dos responden 200). Falta poner la URL de la política en la
      ficha de Play.
- [ ] **Clave de Gemini de pago** (la gratuita puede usar las imágenes de los recibos).
- [ ] **Backups diarios de la base de datos** (`pg_dump` cifrado a Spaces, unos 14 días de retención) y
      la frase correspondiente en la política de privacidad.
