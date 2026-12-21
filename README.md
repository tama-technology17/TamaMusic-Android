# TamaMusic

Aplikasi pemutar musik Android minimalis: cari lagu lewat YouTube Music (melalui
InnerTubeX), putar secara streaming, dan lanjutkan pemutaran di latar belakang.
Dibangun dengan Kotlin, Jetpack Compose (Material 3), Media3 ExoPlayer, MVVM, dan
Coroutines/Flow.

> Proyek ini bukan produk resmi YouTube/Google. Penggunaan tunduk pada Ketentuan
> Layanan YouTube. Tidak ada login, pembobolan pembatasan akses, atau DRM.

## Fitur

- **Beranda** — sapaan waktu, chips section, quick picks, dan rail rekomendasi
  dengan target minimal ±34 lagu unik dari API asli. Pull-to-refresh dan tombol
  refresh manual memuat ulang rekomendasi terbaru. Kartu pilihan cepat, tombol
  acak rekomendasi, dan pintasan pencarian memudahkan mulai mendengarkan.
  Ditambah **Top Global** dan **Top Indonesia** dari playlist resmi YouTube
  Charts (dicari ulang saat refresh, bukan daftar lagu hardcoded), hero singkat
  lagu peringkat 1 dunia, baris tangga lagu bernomor dengan tombol putar/acak
  per bagian, serta rail **Terus dengarkan** dari riwayat lokal.
- **Rekomendasi personal on-device** — riwayat dengar lokal (DataStore) dipakai
  untuk menyusun section “Karena kamu mendengarkan …”, lagu terkait, artis serupa,
  album, dan artis. Algoritma belajar dari perilaku (selesai/didengar lama/
  diulang/favorit/playlist = positif; skip cepat/“kurang suka” = negatif) tanpa
  field kategori apa pun pada lagu. Tanpa login/backend.
- **Pencarian personal** — hasil search diperingkat dari relevansi teks/API,
  pagination, halaman artis yang relevan, lagu terkait, popularitas sumber, dan
  skor selera user. Pencarian terakhir disimpan lokal dan muncul sebagai chips.
- **Koleksi** — tab baru untuk Favorit, Terakhir diputar, Sering didengar, dan
  playlist user (buat/ganti nama/hapus/tambah/hapus lagu, putar semua/acak).
  Menu lagu di semua daftar berisi favorit, playlist, antrean, putar berikutnya,
  kurang suka, dan bagikan.
- **Detail album & artis** — halaman album dengan semua lagu (termasuk pagination)
  dan rilisan serupa, serta halaman artis dengan lagu terpopuler, album/single,
  dan artis serupa dari InnerTubeX.
- **Widget Now Playing 4×2** — widget layar utama dengan sampul, judul/artis,
  progres, dan tombol sebelumnya/putar-jeda/berikutnya; ketuk area utama untuk
  membuka pemutar. State disimpan lokal dan didorong dari pemutar, bukan polling.
- **Player lanjutan** — seekbar kustom dengan buffered progress, bubble waktu
  saat scrub, tap/drag-to-seek, dan posisi yang dihaluskan berbasis frame;
  cover player dimuat hingga 1024px, target sentuh ikon 48dp, timer tidur di
  menu titik tiga, judul panjang marquee, dan album yang sama dengan judul
  disembunyikan. Antrean, shuffle, repeat, dan favorit tetap tersedia.
- **Lirik tersinkronisasi multi-sumber** — engine lirik dengan pilihan provider
  oleh user (Otomatis sesuai urutan custom, Pilihan saya global, atau override
  per lagu), cache lokal, offset per lagu, dan atribusi sumber. Animasi
  menyesuaikan data aktual: karaoke per suku kata/kata bila tersedia, animasi
  per baris bila hanya line-sync, dan teks statis bila plain. Posisi aktif
  dicari dengan binary search dari jam Media3 yang diinterpolasi per frame,
  jadi seek/pause/ganti lagu langsung mengikuti tanpa timer terpisah. Auto-scroll
  memakai spring dan berhenti sementara saat digulir manual (aktif lagi otomatis
  atau lewat tombol), plus toggle di Pengaturan. Lirik tampil fullscreen di atas
  player dengan latar artwork lagu yang dikecilkan lalu diskalakan (blur murah,
  tanpa RenderEffect per frame), tint warna dominan, dan tingkat blur yang bisa
  dipilih (Tajam/Ringan/Sedang/Tinggi). Renderer karaoke membungkus kata/suku
  kata ke baris berikutnya agar baris panjang tidak terpotong. Provider yang
  terverifikasi: Better Lyrics, Unison, LiriQo, NetEase Lyrics, LRC.RED, LRCLIB,
  lyrics.ovh, dan InnerTubeX. NetEase menggantikan SimpMusic dan Lyrically
  yang endpoint publiknya mengembalikan 403. InnerTubeX synced lyrics menjadi
  fallback terakhir, diikuti plain lyrics InnerTubeX. Parser TTML/LRC berjalan
  di `Dispatchers.Default` dan memakai Accompanist Lyrics Core (Apache-2.0);
  renderer karaoke dibuat di Compose Material 3 (AMLL Compose tidak dipakai
  karena berlisensi AGPL).
- **Image to Music Search** — pilih tangkapan layar daftar lagu lewat Android
  Photo Picker; ML Kit Text Recognition (model Latin terbundel) membaca teks
  secara lokal di perangkat tanpa AI generatif. Ekstraktor berbasis bounding box
  mengelompokkan label multi-baris, membuang noise status bar/header, membaca
  grid seperti kolase 4×4 dalam urutan baris, memisahkan artis, dan
  menghilangkan duplikat. Judul/artis bisa diedit atau dihapus sebelum semua
  dicari paralel (maks. 3 request) lewat InnerTubeX filter `SONGS`; setiap item
  menampilkan satu hasil teratas dengan sampul, judul, artis, dan tombol putar
  yang terhubung ke pemutar yang sama.
- **Cache Beranda offline** — payload Beranda terakhir disimpan lokal dan tetap
  ditampilkan bila jaringan gagal; hanya metadatanya, bukan file audio.
- **Pencarian** — pencarian lagu dengan debounce 450 ms, status memuat, kosong,
  dan galat; hasil menampilkan sampul, judul, artis/album, dan durasi.
- **Pemutar** — sampul besar, judul/artis/album, play/pause, seekbar, sebelumnya/
  berikutnya, indikator buffering, dan penanganan galat dengan tombol ulangi.
- **Mini player** — tampil di atas navigasi bawah, lengkap dengan progres dan
  kontrol cepat.
- **Pemutaran latar belakang** — `MediaSessionService` + notifikasi media
  (play/pause/next/prev) lewat Media3.
- **Tema gelap premium** — near-black `#0A090C` dengan aksen emas `#F2C879`,
  tipografi Manrope + Instrument Serif, kartu membulat, transisi sederhana.
  Seluruh ikon memakai set garis **Lucide** (24dp, stroke 2dp, ujung membulat)
  sebagai `ImageVector` lokal, tanpa dependensi ikon tambahan.

## Arsitektur

```
app/src/main/java/com/tamamusic/
├── MainActivity.kt
├── TamaMusicApplication.kt
├── di/AppContainer.kt              # DI manual (tanpa Hilt)
├── data/
│   ├── remote/
│   │   ├── InnerTubeClient.kt      # Satu stack Ktor + InnerTubeX per proses
│   │   └── StreamProvider.kt       # Resolusi stream + cache URL bertanda tangan
│   ├── local/                        # ListeningHistory, Library, Preferences, HomeCache, Lyrics (DataStore)
│   ├── image/                        # OCR lokal ML Kit + ekstraksi judul berbasis koordinat
│   ├── lyrics/                       # LyricsManager + provider HTTP/world clients
│   └── repository/MusicRepository.kt
├── domain/model/                   # Track, HomeSection, AppResult, ResolvedStream, TasteEngine/grouping
├── player/
│   ├── MusicService.kt             # ExoPlayer + MediaSession + notifikasi
│   ├── PlayerManager.kt            # MediaController, StateFlow UI, antrean
│   ├── TrackDataSource.kt          # Skema URI tamamusic://stream/<id>
│   └── SabrAudioDataSource.kt      # Jembatan SABR ⇄ DataSource Media3
├── navigation/TamaMusicApp.kt      # Dua tab + overlay pemutar penuh
├── ui/
│   ├── home/, search/, imagesearch/, player/, album/, artist/, library/, settings/
│   ├── components/                 # Baris/kartu lagu, mini player, skeleton, dll.
│   └── theme/                      # Warna, tipografi, bentuk
└── util/Format.kt
```

Aliran data satu arah:

```
UI (Compose) ──event──▶ ViewModel ──suspend──▶ Repository ──▶ InnerTubeX
     ▲                                             │
     └──────── StateFlow<UiState> ◀────────────────┘

UI ──perintah──▶ PlayerManager ──MediaController──▶ MusicService (ExoPlayer)
     ▲                    │
     └── StateFlow<PlayerUiState> ◀── listener + ticker 500 ms
```

Composable tidak pernah memanggil jaringan secara langsung. Semua status
memuat/kosong/galat ditangani di ViewModel.

## Cara kerja pemutaran

1. Setiap lagu masuk ke antrean sebagai `MediaItem` dengan URI
   `tamamusic://stream/<videoId>` dan metadata untuk notifikasi.
2. Saat ExoPlayer membuka URI tersebut, `TrackDataSource` meminta
   `StreamProvider` mengekstrak stream lewat InnerTubeX (timeout 45 detik).
3. Bila InnerTubeX memberi URL progresif, audio dibaca langsung dengan header
   yang diminta YouTube. Bila hanya tersedia SABR, `SabrAudioDataSource`
   menjembatani `SabrAudioStream.bytes()` ke API `DataSource` Media3 yang
   blocking, dengan buffer terbatas dan estimasi posisi untuk seek.
4. URL bertanda tangan hanya hidup di memori dan tidak pernah dicatat ke log.
   Cache disegarkan sebelum kedaluwarsa.

## Cara kerja rekomendasi Beranda

1. `PlayerManager` mencatat durasi yang benar-benar didengar, selesai vs skip,
   sumber pemutaran, serta sinyal eksplisit favorit/playlist/dislike ke DataStore
   lokal — maksimal 200 event terakhir.
2. `TasteEngine` memberi skor artis/album/lagu: favorit dan playlist kuat, selesai
   kuat, didengar lama positif, skip cepat negatif kecil, dislike lebih negatif;
   sinyal lama meluruh (±30 hari) dan sesi terakhir berbobot ekstra.
3. Repository menggabungkan home, chip mood yang dirotasi saat refresh, halaman
   artis (top songs + album), lagu terkait dari watch-queue terakhir, artis serupa,
   charts untuk eksplorasi/popularitas, lalu grouping album/artis. Kandidat
   beragam dibatasi per artis dan yang terlalu sering diputar diturunkan urutannya.
4. Sumber tambahan yang gagal/timeout tidak menggagalkan Beranda — yang tampil
   adalah hasil terbaik yang tersedia, tanpa lagu palsu/duplikat pengisi. Bila
   jaringan gagal total, cache Beranda terakhir dipakai sebagai fallback.

## Build

Prasyarat: JDK 21 dan Android SDK dengan platform **37.1** (compileSdk 37.1)
serta build-tools 37.0.0.

```bash
export JAVA_HOME="$HOME/.local/opt/jdk-21.0.13.1+2"   # sesuaikan
export ANDROID_HOME="$HOME/Android/Sdk"               # sesuaikan

./gradlew :app:assembleDebug     # APK debug (sudah ditandatangani debug key)
./gradlew :app:assembleRelease   # APK release (R8 + resource shrink)
./gradlew :app:lintDebug
```

Hasil:

- Debug: `app/build/outputs/apk/debug/app-debug.apk`
- Release: `app/build/outputs/apk/release/app-release.apk` (ditandatangani
  `keystore.properties` bila tersedia; tanpa itu menjadi unsigned)

Pasang APK debug ke perangkat:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Untuk APK release, tanda tangani dengan keystore sendiri (`apksigner`) sebelum
distribusi. Ukuran APK debug terakhir ±23 MB.

## Batasan yang diketahui

- Ekstraksi stream diuji dari mesin build dengan IP pusat data. YouTube
  menolaknya dengan `LOGIN_REQUIRED`/“Sign in to confirm you’re not a bot”,
  sehingga jalur audio tidak dapat diverifikasi end-to-end di sini. Dari IP
  residensial perangkat nyata hasilnya bisa berbeda. Aplikasi menampilkan pesan
  yang jelas bila ini terjadi.
- Belum ada pengujian di perangkat fisik/emulator pada lingkungan build ini
  (tidak ada akselerasi KVM). Verifikasi terbatas pada kompilasi, R8, dan lint.
- Tidak ada login, unduhan audio offline, atau sinkronisasi akun. Cache Beranda
  hanya menyimpan metadata lagu. Rekomendasi personal sepenuhnya on-device.
- Lirik mengikuti ketentuan tiap provider (client identification, atribusi,
  dan batas request). Provider yang memerlukan API key/khusus client ditandai
  nonaktif di pemilih sumber, bukan dipanggil secara paksa.
- InnerTubeX berlisensi GPL-3.0. Bila APK dibagikan, kewajiban lisensi GPL-3.0
  berlaku untuk karya turunan ini. Kode sumber disediakan di repositori ini.
- Ikon Lucide berlisensi ISC. Path data disalin ke resource vektor lokal dengan
  catatan lisensi di setiap file.
- Model OCR Latin ML Kit dibundel ke APK agar OCR tetap berjalan lokal tanpa
  Play Services atau unduhan model tambahan; konsekuensinya ukuran APK release
  bertambah.

## Checklist uji manual di perangkat

1. Aplikasi terbuka tanpa crash; tema gelap dan tipografi tampil benar.
2. Beranda memuat rel lagu (atau menampilkan galat + tombol ulangi saat offline).
3. Ketik kata kunci di Pencarian: spinner muncul, hasil berubah setelah berhenti
   mengetik ±450 ms; kueri tanpa hasil menampilkan keadaan kosong.
4. Ketuk lagu: mini player muncul, tombol putar berubah, seekbar berjalan.
5. Buka pemutar penuh: sampul, judul, artis, album tampil; play/pause, seek,
   sebelumnya/berikutnya berfungsi dan sinkron dengan mini player.
6. Tekan Home: musik tetap berjalan; notifikasi media muncul dengan kontrol.
7. Kunci layar: playback berlanjut; kontrol notifikasi/lockscreen berfungsi.
8. Matikan jaringan saat memutar lagu baru: muncul pesan galat yang ramah,
   aplikasi tidak crash; tombol ulangi berfungsi setelah jaringan pulih.
9. Putar lagu secara berurutan sampai akhir antrean; tombol berikutnya nonaktif
   di lagu terakhir.
10. Rotasi layar dan buka-tutup aplikasi: status pemutaran tetap konsisten.
11. Tambahkan widget Now Playing 4×2: sampul, judul/artis, dan progres tampil;
    tombol prev/play-jeda/next bekerja dan ketukan area utama membuka pemutar.
12. Di Pencarian, ketuk “Cari dari gambar”, pilih tangkapan layar berisi daftar
    lagu: OCR berjalan lokal, judul yang diekstrak bisa diedit/dihapus, lalu
    “Cari semua lagu” menampilkan progres dan satu hasil teratas per judul yang
    dapat diputar. Uji juga gambar tanpa teks dan mode pesawat untuk galat.

Jika muncul “YouTube meminta verifikasi untuk lagu ini”, itu respons sisi
YouTube untuk permintaan tanpa sesi, bukan bug UI. Coba lagu lain atau jaringan
lain.

## Lisensi & hak cipta

- Kode aplikasi ini mengikuti lisensi GPL-3.0 karena bergantung pada InnerTubeX
  (GPL-3.0).
- Audio dan metadata berasal dari YouTube; hak cipta tetap milik pemiliknya.
- Proyek ini tidak memuat lagu, tidak menyediakan unduhan, dan tidak mengakali
  iklan, login, atau DRM.
