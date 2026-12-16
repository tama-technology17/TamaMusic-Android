# Pembaruan aplikasi di dalam aplikasi (in-app updater)

TamaMusic memeriksa rilis terbaru di GitHub Releases repo
`https://api.github.com/repos/tama-technology17/TamaMusic-Android/releases/latest`
(tanpa token; repo publik) dan memasang APK lewat `PackageInstaller` Android.
Tidak ada unduhan lewat browser/WebView dan tidak ada dependency baru.

## Bootstrap: kenapa 1.6.13 harus dipasang manual sekali

Kode updater hanya ada mulai **1.6.13 (versionCode 15)**. Perangkat yang masih
memakai 1.6.12 (atau lebih lama) belum punya tombol "Periksa Pembaruan", jadi
tidak bisa memperbarui dirinya sendiri ke 1.6.13. Rilis 1.6.13 dibagikan
manual seperti biasa (unduh APK dari GitHub/F-Droid/PC lalu pasang). Mulai
dari 1.6.13 dan seterusnya, semua rilis bisa dipasang dari dalam aplikasi:
Pengaturan → Aplikasi → **Periksa Pembaruan**.

## Format rilis yang kompatibel

Satu rilis GitHub Release yang sudah diterbitkan (`latest`) dengan:

1. **Satu asset APK** bernama persis seperti nilai `apkAsset` di metadata,
   misalnya `TamaMusic-1.6.14.apk` (rename dari `app-release.apk` hasil build).
2. **Satu blok metadata** di badan rilis (fenced code block `tama-update`).
   Blok ini dibuang dari changelog yang ditampilkan ke pengguna. Tag rilis
   (mis. `v1.6.14`) **tidak** pernah dipakai sebagai versi — yang dibandingkan
   adalah `versionCode` numerik di metadata ini.
3. Changelog ditulis di badan rilis di luar blok metadata.

Contoh badan rilis:

````markdown
Perbaikan pemutaran dan unduhan offline.
- Judul catatan rilis pertama

```tama-update
{
  "versionCode": 16,
  "versionName": "1.6.14",
  "packageName": "com.tamamusic",
  "apkAsset": "TamaMusic-1.6.14.apk",
  "sizeBytes": 4688358,
  "sha256": "64 karakter heksadesimal huruf kecil",
  "signerSha256": "cb08b4ea54b53d80509f6aad96b4bd63228dcb5350e2654aafc561a6fb5d22f8"
}
```
````

Aturan keras yang ditegakkan aplikasi (`ReleaseParser`, `ApkValidation`):

- `versionCode`, `versionName`, `packageName`, `apkAsset`, `sizeBytes`,
  `sha256`, `signerSha256` wajib ada dan valid. `sizeBytes` harus sama dengan
  ukuran asset di GitHub; jika GitHub menyediakan `assets[].digest`
  (`sha256:...`), nilainya harus sama dengan `sha256` metadata.
- `packageName` harus `com.tamamusic` dan URL unduh asset harus HTTPS di
  `github.com` / `api.github.com` / `*.githubusercontent.com`.
- Pembaruan hanya ditawarkan bila `versionCode` metadata **lebih besar** dari
  versi terpasang. Samadengan/lebih kecil → "Sudah versi terbaru".
- `signerSha256` metadata harus sama dengan sertifikat aplikasi terpasang
  sebelum tombol unduh ditawarkan.
- Setelah unduhan selesai, aplikasi memeriksa ulang **sebelum** memasang:
  ukuran file, SHA-256 isi file, nama paket APK, `versionCode` APK (harus
  sama dengan metadata dan lebih besar dari terpasang), dan sertifikat
  penandatangan APK (harus sama dengan aplikasi terpasang **dan** metadata).
  APK yang gagal satu saja pemeriksaan dihapus dan tidak pernah dikirim ke
  installer.

### Rilis 1.6.13 yang sudah dibangun dan diverifikasi

APK berikut sudah dibangun dari kode repo ini (`:app:assembleRelease`,
`apksigner` SHA-256 sertifikat `cb08b4ea…22f8`, sama seperti rilis sebelumnya),
disalin sebagai `TamaMusic-1.6.13.apk`. Blok `tama-update` siap salin untuk
tag `v1.6.13` (nilai `sha256`/`sizeBytes` dari APK final tersebut — hitung
ulang bila APK dibangun ulang):

````markdown
Pembaruan aplikasi di dalam aplikasi: sekarang TamaMusic bisa memeriksa,
mengunduh, dan memasang rilis terbaru langsung dari Pengaturan → Aplikasi →
Periksa Pembaruan. Mulai dari versi ini, rilis berikutnya bisa dipasang
tanpa browser.

```tama-update
{
  "versionCode": 15,
  "versionName": "1.6.13",
  "packageName": "com.tamamusic",
  "apkAsset": "TamaMusic-1.6.13.apk",
  "sizeBytes": 4688358,
  "sha256": "bf92997a21da389a953e452c34c3ae45369dee7d0606a26a609d48bd0d3f43d1",
  "signerSha256": "cb08b4ea54b53d80509f6aad96b4bd63228dcb5350e2654aafc561a6fb5d22f8"
}
```
````

## Membuat rilis baru

1. Naikkan `versionCode`/`versionName` di `app/build.gradle.kts` (monoton naik).
2. Build APK rilis yang bertanda tangan dengan keystore yang sama seperti
   biasa (`:app:assembleRelease` memakai `keystore.properties` yang sudah ada;
   jangan pernah membuat key baru).
3. Hitung `sizeBytes` dan `sha256` dari APK final:
   `stat -c%s TamaMusic-<versi>.apk` dan `sha256sum TamaMusic-<versi>.apk`.
   `signerSha256` ambil dari
   `apksigner verify --print-certs` (V2/V3 certificate SHA-256 digest) —
   untuk keystore saat ini nilainya tetap
   `cb08b4ea54b53d80509f6aad96b4bd63228dcb5350e2654aafc561a6fb5d22f8`.
4. Buat GitHub Release (tag misalnya `v1.6.14`) di repo
   `tama-technology17/TamaMusic-Android`, unggah APK yang sudah di-rename,
   dan tempel blok `tama-update` + changelog seperti contoh di atas.
5. Terbitkan (jangan draft) agar endpoint `releases/latest` menemukannya.

Contoh dengan GitHub CLI (opsional):

```bash
gh release create v1.6.14 app/build/outputs/apk/release/TamaMusic-1.6.14.apk \
  --repo tama-technology17/TamaMusic-Android \
  --title "TamaMusic 1.6.14" \
  --notes-file body.md
```

## Alur di perangkat

Pengaturan → Aplikasi → Periksa Pembaruan → (dialog)

- Memeriksa → tersedia (versi, ukuran, tanggal, changelog) → **Unduh
  pembaruan**. Unduhan memakai `DownloadManager` Android: berjalan di
  background meski aplikasi ditutup, progres/persen/byte ditampilkan,
  bisa dibatalkan, dan dilanjutkan otomatis bila aplikasi dibuka lagi.
  File singgah di folder khusus aplikasi (`getExternalFilesDir`, tanpa izin
  penyimpanan), lalu dipindah ke penyimpanan internal aplikasi
  (`filesDir/updates`) hanya setelah lolos validasi.
- Pemeriksaan keamanan (checksum/paket/versi/tanda tangan) → **Instal
  sekarang** → izin `REQUEST_INSTALL_PACKAGES` (`canRequestPackageInstalls()`):
  bila belum diizinkan, aplikasi membuka pengaturan Android
  ("Instal aplikasi tidak dikenal" khusus TamaMusic); setelah pengguna
  mengizinkan dan kembali, pemasangan dilanjutkan otomatis.
- Pemasangan lewat sesi `PackageInstaller`: konfirmasi resmi Android selalu
  muncul (tidak pernah dilewati). Status sukses/dibatalkan/gagal dipetakan
  ke pesan bahasa Indonesia; kegagalan pemasangan mempertahankan APK agar
  bisa dicoba lagi.
- Error jaringan/timeout/rate-limit GitHub/server, tidak ada rilis, metadata
  rusak, dan semua kegagalan validasi ditampilkan sebagai pesan Indonesia
  yang jelas dengan tombol coba lagi. Pemeriksaan otomatis berkala dan
  pemeriksaan saat aplikasi dibuka **tidak** dilakukan — hanya manual.

## Uji perangkat (old → new)

Karena updater baru ada di 1.6.13+, uji sukses harus memakai build yang
sudah mengandung updater sebagai versi "lama":

1. Pasang build 1.6.13 (15) secara manual di perangkat uji. Buat favorit,
   playlist, dan unduh satu lagu offline sebagai penanda data.
2. Publikasikan rilis uji berikutnya (mis. build `versionCode 16` /
   `1.6.14` dari kode yang sama, atau build sementara) dengan format di atas.
3. Di perangkat (versi 15): Pengaturan → Aplikasi → Periksa Pembaruan →
   dialog versi baru → Unduh → batalkan sekali (file singgah bersih) →
   unduh lagi sampai selesai → bila diminta, izinkan instal dari pengaturan
   Android → Instal sekarang → konfirmasi Android.
4. Pastikan aplikasi terbuka sebagai versi baru, dan favorit/playlist/
   unduhan offline tetap ada (data tidak hilang).
5. Uji negatif (opsional, rilis terpisah): metadata dengan `sha256` salah
   harus ditolak sebelum instal; mode pesawat harus menampilkan pesan tidak
   ada koneksi; pemeriksa yang sama pada versi yang sama harus menampilkan
   "Sudah versi terbaru".

Uji di atas hanya bisa dibuktikan di perangkat/emulator nyata; hasil build
dan unit test JVM tidak membuktikan perilaku `DownloadManager`/
`PackageInstaller` di perangkat.
