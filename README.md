# MEGA Special Build — Multi Account Unlimited + Liquid Glass

APK build CI untuk **meganz/android** branch `task/special-build-v15.7` dengan fitur tambahan:

- **Multi Account tanpa batas** — simpan banyak sesi MEGA, pindah akun dengan sekali ketuk
- **Add Account** — tambah akun baru langsung dari panel (tanpa logout permanen)
- **Batch Delete Account** — hapus banyak akun sekaligus (mode multi-select)
- **Liquid Glass UI** — panel kaca cair (blur + lensa refraksi AGSL + specular highlight) meniru
  [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass), dibangun self-contained
  karena library aslinya butuh Compose 1.10+/Kotlin 2.2+ sedangkan aplikasi ini Compose 1.7/Kotlin 2.1

## Cara kerja CI

Repo ini **tidak** berisi full source MEGA (repo upstream sangat besar). Sebagai gantinya:

1. Workflow checkout `meganz/android @ task/special-build-v15.7` langsung dari upstream
2. `scripts/apply_patch.sh` menimpa/menambah 18 file di folder `patch/` ke tree upstream
3. Build `:app:assembleGmsDebug` (debug APK, flavor gms)
4. APK diupload ke:
   - **GitHub Release** (permanen)
   - **tmpfiles.org** (kalau size <= 100MB, kedaluwarsa ±60 menit)
   - Link dibuat otomatis sebagai Issue `[BUILD OK]`

## Struktur

```
.github/workflows/build-apk.yml   # CI: checkout upstream + overlay patch + build + upload
scripts/apply_patch.sh            # overlay patch ke tree upstream
patch/                            # 18 file (modifikasi + file baru)
AGENTS.md                         # arsitektur, keputusan desain, memori instruksi user
```

## Daftar file patch

| File | Status |
| --- | --- |
| `data/.../multiaccount/MultiAccountStore.kt` | NEW — store sesi unlimited (JSON private dir) |
| `data/.../gateway/preferences/CredentialsPreferencesGateway.kt` | MOD — dibuat public |
| `data/.../repository/DefaultLoginRepository.kt` | MOD — hook logout → `removeSession` |
| `data/.../repository/account/DefaultAccountRepository.kt` | MOD — hook `saveAccountCredentials` → `upsertAndSetActive` |
| `app/.../presentation/multiaccount/LiquidGlass.kt` | NEW — engine liquid glass |
| `app/.../presentation/multiaccount/AccountSwitcherScreen.kt` | NEW — UI panel glass (Compose) |
| `app/.../presentation/multiaccount/AccountSwitcherViewModel.kt` | NEW — switch/add/batch-delete |
| `app/.../main/ManagerActivity.kt` | MOD — host overlay + snapshot window |
| `app/.../main/drawer/ManagerDrawerFragment.kt` | MOD — baris "Multi Akun" di drawer |
| `app/.../presentation/login/LoginViewModel.kt` | MOD — `applyActiveMultiAccountSession` |
| `app/.../presentation/login/LoginFragment.kt` | MOD — guard mode add-account |
| `app/.../utils/Constants.java` | MOD — `EXTRA_ADD_ACCOUNT` |
| `app/src/main/res/layout/activity_manager.xml` | MOD — ComposeView overlay |
| `app/src/main/res/layout/navigation_view_layout.xml` | MOD — section drawer |
| `app/src/main/res/values/strings.xml` | MOD — string EN |
| `app/src/main/res/values-in/strings.xml` | MOD — string ID |
| `app/src/main/res/drawable/ic_multiaccount.xml` | NEW — ikon |
| `gradle/catalogs/lib.versions.toml` | MOD — bannerviewpager 3.5.3 (3.4.0 error di JitPack) |

## Memicu build

- Otomatis: setiap push yang mengubah `patch/**`, `scripts/**`, atau workflow
- Manual: tab **Actions** → *Build MEGA Special APK* → **Run workflow**

## Catatan

- APK **debug** (flavor `gms`), signed debug key — untuk penggunaan pribadi/testing.
- Push notification FCM tidak berfungsi (google-services.json resmi MEGA tidak dipakai).
- Lihat `AGENTS.md` untuk arsitektur lengkap multi-account.
