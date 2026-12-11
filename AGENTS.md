# AGENTS.md — Memori Proyek MEGA Special Build (Multi Account + Liquid Glass)

> File ini WAJIB dibaca agent sebelum melanjutkan pekerjaan apa pun pada repo ini.
> Berisi instruksi asli user, keputusan desain, dan cara kerja CI. Jangan hapus bagian
> "PERINTAH USER" — itu permintaan user yang harus diingat dari awal hingga lanjut.

## PERINTAH USER (awal, jangan dilupakan)

1. Clone repo `https://github.com/meganz/android` branch `task/special-build-v15.7`.
2. Buat aplikasinya bisa **multi account bebas tanpa batas**.
3. Ada **hapus akun (batch hapus akun)**.
4. Ada **add account**.
5. Implementasikan **liquid glass** — referensi:
   - `https://github.com/Kyant0/AndroidLiquidGlass` (library Compose "Backdrop", kini `io.github.kyant0:backdrop`)
   - Tutorial referensi gaya: `https://kotlinlang.org/docs/multiplatform/ios-liquid-glass.html` (Liquid Glass iOS 26 — panel kaca melayang di atas konten)
6. Baca penuh source code dan pahami implementasinya sebelum coding.
7. ~~Build di sandbox~~ → **DIUBAH USER: build di GitHub Actions user saja** ("build di gh action saya aja").
8. Jika build berhasil, **upload ke tmpfiles.org**.
9. Buat AGENTS.md ini sebagai memori instruksi user.

Bahasa user: **Indonesia**. Balas selalu dalam Bahasa Indonesia.

## Status (per 2026-12-11, sesi ketiga)

- [x] Implementasi multi-account + liquid glass SELESAI dan **pernah lolos kompilasi** di sandbox
      (kapt gmsDebug sukses; task terakhir `:app:compileGmsDebugKotlin` gagal hanya karena OOM 4GB).
- [x] Sandbox ter-recycle → source di-reimplementasi dari arsitektur AGENTS.md; 3 file inti Compose
      dipulihkan verbatim dari konteks sesi.
- [x] Strategi CI: **driver repo** `mega-special-build` berisi patch overlay 18 file + workflow;
      CI checkout upstream langsung (fork diblokir permission GitHub App).
- [ ] **BLOKIR: user harus membuat repo `mega-special-build` manual di GitHub** (App tidak punya izin
      create repository / fork). Setelah repo ada → push_files → CI jalan → APK.
- [ ] Build hijau di Actions → link tmpfiles.org + Release.

## Arsitektur Multi-Account (WAJIB dipahami)

Prinsip: **session string MEGA tetap valid server-side selama tidak di-logout server**.
"Switch" = simpan session → **local logout** (session tak hilang) → restart → auto fastLogin
dengan session akun aktif via jalur login bawaan.

1. **`MultiAccountStore.kt`** (`data/.../multiaccount/`) — JSON `filesDir/multiaccounts.json`:
   `{managed, active, accounts:[{email, session, first_name, last_name, handle, last_active}]}`.
   API: `reload()`, `upsertAndSetActive(email, session, ...)`, `setActive(email)`,
   `activeAccount()`, `isManaged()`, `removeAccounts(Set<String>): String?` (return email akun
   aktif yang terhapus), `removeSession(email)`. StateFlow: `accounts`, `activeEmail`, `managed`.
2. **Hook login**: `DefaultAccountRepository.saveAccountCredentials()` →
   `multiAccountStore.upsertAndSetActive(email, session, handle)` — satu titik masuk SEMUA jalur login.
3. **Hook logout**: `DefaultLoginRepository.logout()` → baca email dari credentials SEBELUM
   `clear()` → `multiAccountStore.removeSession(email)` (session jadi invalid server-side).
4. **Resume akun aktif**: `LoginViewModel.applyActiveMultiAccountSession()` dipanggil di
   `fastLogin()` setelah `updateCredentials()`: override `accountSession.session` dengan session
   akun aktif dari store; kalau `managed && activeAccount==null` (semua akun dihapus) →
   `localLogoutUseCase + clearUserCredentialsUseCase` → reset state → form login tampil.
5. **Add account**: `AccountSwitcherViewModel.addAccount()` → snapshot session sekarang ke store →
   `LocalLogoutUseCase` → restart proses (PendingIntent + `Runtime.exit(0)`) ke `LoginActivity`
   dengan `Constants.EXTRA_ADD_ACCOUNT=true` → `LoginFragment.finishSetupIntent()` &
   `startFastLogin()` early-return saat extra ada → form login tampil → login baru → hook (2)
   menandai akun baru aktif.
6. **Batch delete**: panel mode delete multi-select → `removeAccounts(selected)`; kalau akun
   aktif ikut terhapus → credentials DataStore dibersihkan di store → local logout → restart.
7. **UI glass**: baris "Multi Akun" di drawer (`navigation_drawer_multi_account_section` di
   `navigation_view_layout.xml`, listener di `ManagerDrawerFragment`) →
   `ManagerActivity.showMultiAccountPanel()` → snapshot decorView ke Bitmap (delay 320ms agar
   drawer tutup) → overlay `ComposeView` (`multi_account_compose_view` di `activity_manager.xml`)
   → `AccountSwitcherRoute` (Compose) dengan `GlassDimOverlay` + `GlassPanel`.

## Liquid Glass (kenapa engine self-contained)

- Library `io.github.kyant0:backdrop` (semua versi) butuh Compose 1.10+/Kotlin 2.2+;
  app ini Kotlin 2.1.0 + Compose BOM 2025.03.01 (ui 1.7.8) → upgrade memaksa rebuild seluruh
  graph KSP/Hilt/kapt → terlalu berisiko.
- `LiquidGlass.kt` meniru tekniknya dengan API Compose 1.7:
  `rememberGraphicsLayer()` + `GraphicsLayer.record` + `renderEffect`:
  - API 33+: `RuntimeShader` AGSL (lens refraction + chromatic aberration + fresnel) chained
    setelah `createBlurEffect`.
  - API 31–32: blur saja. API <31: frosted surface saja.
  - Specular: gradient sheen + border highlight 1.2dp.
- Backdrop snapshot diambil dari `window.decorView.draw(Canvas(bitmap))` di ManagerActivity.

## Cara kerja CI (repo ini)

- Workflow `.github/workflows/build-apk.yml`, trigger: push ke `patch/**`, `scripts/**`,
  workflow file, atau manual (workflow_dispatch).
- Langkah: checkout driver repo → checkout `meganz/android @ task/special-build-v15.7` ke `mega/`
  → `scripts/apply_patch.sh $PWD/mega` → JDK 17 (temurin) → `gradle/actions/setup-gradle@v4`
  → `sed -i 's/-Xmx10248m/-Xmx6144m/' mega/gradle.properties` → `./gradlew :app:assembleGmsDebug`
  → collect APK → tmpfiles.org (jika <=100MB) → `gh release create` dengan APK → issue
  `[BUILD OK]` berisi link.
- AAR SDK prebuilt (`dependency/sdk-20250425.090537-rel.aar`, 57MB) SUDAH committed upstream
  → tidak perlu NDK. `google-services.json` ada di `app/src/gms/` upstream.
- Jangan pindah flavor: hanya `gms` yang punya google-services.json di CI path ini.

## Hal yang TIDAK boleh dilakukan

- Jangan server-logout (`megaApi.logout`) saat ganti akun — mematikan session tersimpan.
  Gunakan `LocalLogoutUseCase`.
- Jangan hapus hook `upsertAndSetActive` di `saveAccountCredentials`.
- Jangan upgrade Kotlin/Compose/bannerviewpager tanpa alasan (bannerviewpager HARUS 3.5.3,
  3.4.0 error di JitPack).
- Jangan rebuild `:sdk` dari source (submodule kosong).
- Jangan pindahkan google-services.json ke root `app/` (path flavor yang valid).
