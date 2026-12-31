# Riset Teknis GrabYT — youtubedl-android, Toolchain 2026, FGS, MediaStore, yt-dlp

- **Tanggal riset:** 31 Desember 2026
- **Lingkup:** aplikasi Android pribadi `app.grabyt` (sideload, share-to-download YouTube → video `Movies/GrabYT` / audio `Music/GrabYT`, yt-dlp on-device + FFmpeg, antrean Room, foreground service `dataSync`, engine mudah di-update).
- **Metode:** hanya sumber primer (GitHub resmi, Maven Central / Google Maven, dokumentasi Android/Kotlin/yt-dlp) ditambah inspeksi langsung artefak AAR/ELF dan API GitHub. **Tidak ada kode aplikasi yang ditulis, tidak ada build yang dijalankan, tidak ada uji perangkat/emulator, tidak ada commit.**
- **Konvensi:** `[FAKTA]` = terverifikasi dari sumber/artefak; `[ASUMSI]` = inferensi yang belum diuji; `[REKOMENDASI]` = keputusan yang diusulkan.

---

## 0. Ringkasan Eksekutif

| Topik | Kesimpulan | Status |
|---|---|---|
| `youtubedl-android` | Pakai `io.github.junkfood02.youtubedl-android:{library,ffmpeg}:0.18.1` dari Maven Central; repo kanonik `yausername/youtubedl-android` (tag `0.18.1`, 16 Nov 2025). | `[FAKTA]` |
| 16 KB page | Wrapper & library luar 64-bit sudah 16 KB-aligned, **tetapi** payload FFmpeg 0.18.1 mengandung 5 library WebP 4 KB-aligned (issue #365, open) dan tidak menyertakan `libc++_shared.so` yang dibutuhkan `librubberband.so` (issue #369, open). | `[FAKTA]` untuk struktur artefak; crash runtime adalah laporan issue, belum diuji sendiri |
| Toolchain | AGP **9.5.3** + Gradle **9.6.0** + JDK **17+** (JDK 25 di mesin ini) + Kotlin **2.5.0** (built-in Kotlin AGP) + KSP **2.3.16** + Compose BOM **2026.12.00** + Room **2.8.5**. | `[FAKTA]` untuk versi & metadata; `[ASUMSI]` untuk hasil build |
| Foreground service | `dataSync` dengan izin `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC`; target API 35+ dibatasi **6 jam / 24 jam** agregat dan wajib implementasi `Service.onTimeout(int,int)`; dilarang start dari `BOOT_COMPLETED`. | `[FAKTA]` |
| Notifikasi | API 33+ butuh runtime permission `POST_NOTIFICATIONS`; izin ini tidak wajib untuk *meluncurkan* FGS, tetapi notifikasi FGS tetap wajib dibuat. | `[FAKTA]` |
| MediaStore | API 29+: insert ke `MediaStore.Video.Media` / `MediaStore.Audio.Media` dengan `RELATIVE_PATH` (`Movies/GrabYT`, `Music/GrabYT`), `IS_PENDING` 1→0, tanpa izin storage untuk file milik sendiri. API 24–28 butuh jalur legacy (`WRITE_EXTERNAL_STORAGE`). | `[FAKTA]` |
| yt-dlp | Rilis stabil terbaru **2026.12.12** (13 Des 2026), butuh Python **≥3.11** (bawaan: 3.12.11). Binary zipimport resmi membawa `yt-dlp-ejs` 0.9.0; bawaan 0.18.1 membawa yt-dlp 2025.11.12 + EJS 0.3.1. QuickJS ≥ `2023-12-9` didukung, < `2025-04-26` lambat; bawaan `2025-04-26`. | `[FAKTA]` |
| PO Token | yt-dlp tidak bisa membuat PO Token; default memakai klien yang belum mewajibkan token, `mweb` + PO Token disarankan saat gagal; download anonim tanpa cookies bisa terkena 403/format terbatas. | `[FAKTA]` |

**Risiko utama yang harus dijawab sebelum implementasi:** (1) apakah cukup memaket ulang `ffmpeg` atau menambal AAR; (2) apakah QuickJS 2025-04-26 cukup cepat untuk UI (issue #371); (3) apakah target perangkat mencakup Android 24–28 dan perangkat 16 KB.

---

## 1. `youtubedl-android`

### 1.1 Repo, rilis, dan artefak

`[FAKTA]` Semua dari GitHub API `yausername/youtubedl-android` dan Maven Central (diakses 31 Des 2026):

- Repo kanonik: <https://github.com/yausername/youtubedl-android>, tidak diarsipkan. Push terakhir `2025-11-16T18:44:30Z`. Branch `master` = tag `0.18.1` (`d725d5c9a1`).
- Fork `JunkFood02/youtubedl-android`: push terakhir `2024-12-02`; POM/README resmi menunjuk ke repo `yausername`.
- Rilis `0.18.1`: dipublikasikan `2025-11-16T18:48:32Z`, ditandai `prerelease: true`, isi: "Add quickJS" (PR #338).
- Rilis `0.18.0` (`2025-09-27`): klaim dukungan 16 KB page size (PR #331).
- Commit terakhir: `d725d5c` bump 0.18.1, `0611bd9` bump yt-dlp binary 2025.11.12, `4e2bb8b` add quickJS.
- Maven Central <https://repo.maven.apache.org/maven2/io/github/junkfood02/youtubedl-android/>: tersedia `library`, `ffmpeg`, `aria2c`, `common`; metadata `<release>0.18.1</release>`, `<lastUpdated>20251116193837</lastUpdated>`; tidak ada versi snapshot.
- Koordinat:
  ```kotlin
  implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
  implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
  // opsional: implementation("io.github.junkfood02.youtubedl-android:aria2c:0.18.1")
  ```
  dengan `mavenCentral()`.
- `minSdk = 24` untuk `library`, `ffmpeg`, `aria2c`, `common` (sumber: `build.gradle.kts` tag `0.18.1`); `compileSdk = 34`; lisensi GPL-3.0.
- Dependensi POM: Kotlin stdlib-jdk8 1.7.22, appcompat 1.4.2, core-ktx 1.8.0, Jackson 2.11.1, commons-io 2.5, commons-compress 1.12.
- AAR memuat 4 ABI: `x86`, `x86_64`, `armeabi-v7a`, `arm64-v8a`. README: set `android:extractNativeLibs="true"` (ondemand extraction), gunakan `abiFilters`/ABI splits; sample memakai `packaging { jniLibs { useLegacyPackaging = true } }`, `splits.abi` 4 ABI + universal APK, dan `android:requestLegacyExternalStorage="true"` hanya untuk API 29.

### 1.2 API publik (tag `0.18.1`)

`[FAKTA]` Sumber: `library/src/main/java/com/yausername/youtubedl_android/YoutubeDL.kt`, `YoutubeDLUpdater.kt`, `YoutubeDLRequest.kt`, `mapper/VideoInfo.kt`.

- `YoutubeDL.getInstance().init(appContext: Context)` — **sinkron**, mengekstrak Python/yt-dlp ke `noBackupFilesDir/youtubedl-android`; contoh resmi menjalankannya di thread IO.
- FFmpeg diinisialisasi terpisah: `FFmpeg.getInstance().init(this)`; Aria2c opsional.
- `execute(request: YoutubeDLRequest, processId: String? = null, callback: ((Float, Long, String) -> Unit)? = null): YoutubeDLResponse`.
- Overload: `execute(request, processId, redirectErrorStream: Boolean = false, callback)`. Callback = `progress: Float`, `etaInSeconds: Long`, `line: String`. `YoutubeDLResponse` = `command`, `exitCode`, `elapsedTime`, `out`, `err`.
- `getInfo(url: String): VideoInfo` / `getInfo(request: YoutubeDLRequest): VideoInfo` (menambahkan `--dump-json`). `VideoInfo`: `title`, `duration` (Int), `thumbnail`, `uploader`, `webpageUrl`, `width`, `height`, `filesize`, `filesize_approx`, `formats: ArrayList<VideoFormat>`; `VideoFormat`: `formatId`, `ext`, `vcodec`, `acodec`, `width`, `height`, `fileSize`, `fileSizeApproximate`.
- `destroyProcessById(id: String): Boolean` — membunuh child process (`pstree ... | xargs kill`) lalu `Process.destroy()`; ID duplikat melempar `YoutubeDLException`; pembatalan memunculkan `CanceledException`.
- `execute` **otomatis menambahkan** `--js-runtimes quickjs:<nativeLibraryDir>/libqjs.so`, `--ffmpeg-location <nativeLibraryDir>/libffmpeg.so`, dan `--no-cache-dir` (kecuali `--cache-dir` diberikan). Tidak ada opsi resmi mematikan QuickJS (issue #371).
- `updateYoutubeDL(appContext: Context, updateChannel: UpdateChannel = UpdateChannel.STABLE): UpdateStatus?` dengan status `DONE`, `ALREADY_UP_TO_DATE`. Channel: `STABLE` → `https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest`; `NIGHTLY` → repo `yt-dlp-nightly-builds`; `MASTER` → repo `yt-dlp-master-builds`. Updater memilih asset bernama persis `yt-dlp`, unduh HTTPS (connect 5 dtk / read 10 dtk), simpan ke `noBackupFilesDir`. **Tidak terlihat verifikasi tanda tangan/hash.** `version(appContext)` dan `versionName(appContext)` tersedia.

`[REKOMENDASI]` Karena `init()` memblokir dan melakukan ekstraksi, panggil sekali di IO dispatcher sebelum `execute` pertama; jangan di main thread. Untuk update engine: pakai `updateYoutubeDL` di latar, tetapi validasi hasil dengan `version()` dan tangani kegagalan jaringan; pertimbangkan mem-verifikasi ukuran/hash secara terpisah karena updater tidak melakukannya (belum ada dukungan resmi untuk hash).

### 1.3 Payload native 0.18.1 (diverifikasi dari AAR)

`[FAKTA]` Hasil ekstrak AAR ke `/tmp/opencode/grabyt-research/inspect/`:

- Python **3.12.11** (commit `ed17169`), FFmpeg **7.1.1** (`f2280ae`), aria2 **1.37.0-2** (`4b2f569`), yt-dlp **2025.11.12**, QuickJS **2025-04-26** (string di `libqjs.so`), `yt-dlp-ejs` **0.3.1** (di dalam `res/raw/ytdlp`).
- README masih menyebut Python 3.8 (stale; issue #362).

### 1.4 Isu kritis yang masih terbuka (semua `open` per 31 Des 2026)

1. **#369 — `ffmpeg:0.18.1` tanpa `libc++_shared.so`** (dibuka 2026-10-14, 0 komentar).
   `[FAKTA]` Diverifikasi sendiri pada keempat ABI: `libc++_shared.so` tidak ada di payload; `librubberband.so` punya `DT_NEEDED libc++_shared.so`. Pada arm64, `libavcodec.so` juga `NEEDED libwebp.so` dan `libwebpmux.so`.
   `[FAKTA]` Laporan issue: di perangkat arm64-v8a, `libffmpeg.so` gagal di-link dengan `library "libc++_shared.so" not found: needed by .../librubberband.so`.
   `[ASUMSI]` Dampak: FFmpeg tidak bisa dijalankan pada perangkat tersebut sampai `libc++_shared.so` (dari NDK, ABI sama) disediakan di direktori native lib aplikasi atau payload FFmpeg ditambal/dibangun ulang. **Belum diuji di perangkat.**

2. **#365 — payload FFmpeg berisi library 4 KB-aligned** (dibuka 2026-09-12).
   `[FAKTA]` Diverifikasi sendiri: di dalam `libffmpeg.zip.so` (payload `usr/lib/*.so`) ada 5 library dengan `PT_LOAD` `p_align = 0x1000` pada `arm64-v8a` dan `x86_64`: `libsharpyuv.so`, `libwebp.so`, `libwebpdecoder.so`, `libwebpdemux.so`, `libwebpmux.so`. Total 107 file `.so` fisik per ABI di payload; library luar 64-bit sudah `0x4000`. Issue melaporkan fatal linker abort saat FFmpeg dimuat di emulator 16 KB.
   `[ASUMSI]` Karena `libavcodec.so` mereferensikan simbol WebP, pemuatan FFmpeg di perangkat 16 KB berisiko gagal saat pertama kali transcode/merge. Emulator 16 KB bisa dipakai untuk reproduksi.

3. **#371 — `libqjs.so` lambat dimuat** (dibuka 2026-10-16, 2 komentar).
   `[FAKTA]` Laporan: load beberapa detik dan terjadi per request; tidak ada opsi resmi mematikan QuickJS karena `execute` selalu menambahkan `--js-runtimes`.
   `[ASUMSI]` Dampak UX: setiap download bisa menambah beberapa detik overhead; membungkus `execute` dalam satu sesi background tidak menghilangkan biaya per proses. Solusi potensial: fork wrapper/PR yang membuat runtime JS dapat dikonfigurasi, atau menerima overhead.

`[FAKTA]` Kebijakan Google Play: semua aplikasi yang menarget API 35+ wajib mendukung 16 KB page pada perangkat 64-bit; mulai **1 Februari 2027** update tanpa dukungan 16 KB tidak bisa dirilis. GrabYT adalah sideload pribadi, jadi kebijakan Play tidak mengikat, tetapi kompatibilitas perangkat tetap relevan. Sumber: <https://developer.android.com/guide/practices/page-sizes>.

---

## 2. Kompatibilitas Toolchain (per 31 Des 2026)

### 2.1 Matriks versi

| Komponen | Versi | Sumber & catatan |
|---|---|---|
| AGP | **9.5.3** (rilis stabil terbaru yang terverifikasi di Google Maven) | `com.android.tools.build:gradle:9.5.3`; `Last-Modified: Wed, 25 Nov 2026 15:59:58 GMT`. |
| Gradle | **9.6.0** (minimum & default untuk AGP 9.5) | Release notes AGP 9.5; wrapper butuh JVM 17–26. |
| JDK | **17+** (mesin: OpenJDK **25.0.5.1**) | AGP 9.5: JDK min/default 17; AGP 9.5.0 memperbaiki warning JDK 25 di `generateReleaseRFile`; Gradle 9.6 mendukung JVM 17–26. |
| Kotlin (KGP) | **2.5.0** | Rilis 2 Des 2026; min Gradle 8.14, kompatibel 8.14–9.8.1, min AGP 8.8.2. AGP 9.5 default KGP 2.2.10; KGP 2.5.0 dipilih lewat plugin Compose 2.5.0 atau classpath KGP di top-level `buildscript`. |
| Android Gradle Plugin + Kotlin | **built-in Kotlin** | AGP 9.5+ tidak mengizinkan plugin `org.jetbrains.kotlin.android`; jangan diterapkan. `kotlin-kapt` tidak kompatibel → pakai KSP. `android.kotlinOptions` pindah ke `kotlin.compilerOptions`; `jvmTarget` default mengikuti `android.compileOptions.targetCompatibility`. |
| KSP | **2.3.16** (terbaru, 16 Des 2026) | KSP 2.3.15 (3 Des 2026) menegakkan min Gradle 8.13+ dan KGP 2.2.10+. KSP 2.3.16 memperbaiki implicit task dependency dengan AGP built-in Kotlin (#3328). |
| Compose BOM | **2026.12.00** | `androidx.compose:compose-bom:2026.12.00`; UI/foundation/animation 1.13.1, Material3 1.5.0. Compose compiler plugin = `org.jetbrains.kotlin.plugin.compose` versi 2.5.0. |
| Room | **2.8.5** (9 Sep 2026) | `room-runtime`, `room-compiler`; minSdk 23 (naik dari 21 sejak 2.8.0); compiler butuh KSP API (deklarasi `2.0.10-1.0.24`, kompatibel dengan KSP 2.x). |
| SDK Build Tools | **36.0.0** (minimum/default AGP 9.5) | Release notes AGP 9.5. |
| `compileSdk` maks | **37** (API max yang didukung AGP 9.5) | Release notes AGP 9.5. |

### 2.2 Interaksi AGP 9.5.3 ↔ KSP ↔ KGP (titik rawan)

`[FAKTA]`
- AGP 9.0–9.5 punya runtime dependency constraint ke `com.google.devtools.ksp:symbol-processing-gradle-plugin:2.2.10-2.0.2` (terlihat di `gradle-9.5.3.module`: `requires 2.2.10-2.0.2`) dan ke `kotlin-gradle-plugin:2.2.10`.
- Docs `migrate-to-ksp`: "In AGP 9.0 through 9.5, AGP includes a runtime dependency constraint on `...:2.2.10-2.0.2`. KSP 2.3.0 and higher already satisfy that constraint."
- KSP 2.3.15+ mewajibkan Gradle 8.13+ dan KGP 2.2.10+; dalam konfigurasi ini Gradle 9.6.0 dan KGP 2.5.0 memenuhinya.
- AGP 9.6 baru melepas constraint KSP dan menaikkan default KGP ke 2.5.0. Dengan AGP 9.5.3, mendeklarasikan KSP 2.3.16 di top-level `plugins`/version catalog tetap dimungkinkan karena KSP 2.3.x ≥ constraint 2.2.10-2.0.2.
- Docs quickstart KSP resmi memakai kombinasi `Kotlin 2.5.0` + `com.google.devtools.ksp` `2.3.15`.

`[ASUMSI]` AGP 9.5.3 + KGP 2.5.0 + KSP 2.3.16 + Room 2.8.5 seharusnya dapat dikonfigurasi tanpa konflik resolusi. Ini **belum diuji build** di sesi ini karena build dilarang.

`[REKOMENDASI]` Konfigurasi yang diusulkan:
- `gradle-wrapper.properties`: `gradle-9.6.0-bin.zip`.
- Root `build.gradle.kts`: daftarkan `com.android.application` 9.5.3, `org.jetbrains.kotlin.plugin.compose` 2.5.0, `com.google.devtools.ksp` 2.3.16 (`apply false`).
- **Jangan** terapkan `org.jetbrains.kotlin.android`; jika perlu memaksa KGP 2.5.0 secara eksplisit, tambahkan `classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")` di `buildscript` top-level.
- `compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }` dan `kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }` (tetapkan eksplisit; jangan mengandalkan default). Ini juga memenuhi kebutuhan `room-compiler` (JVM 17).
- `compileSdk = 37`, `targetSdk = 37` (atau 36 jika ingin lebih konservatif), `minSdk = 24`. Perlu diingat `targetSdk 35+` mengaktifkan timeout `dataSync` 6 jam.
- Room: `implementation("androidx.room:room-runtime:2.8.5")`, `implementation("androidx.room:room-ktx:2.8.5")`, `ksp("androidx.room:room-compiler:2.8.5")`.

`[FAKTA]` Observasi lingkungan (bukan hasil build): di mesin ini JDK 25.0.5.1 terpasang, wrapper `gradle-9.6.0-bin` ada di cache, dan artefak AGP 9.5.3, KGP 2.5.0, KSP 2.3.16, Compose BOM 2026.12.00, Room 2.8.5 sudah pernah ter-resolve di `~/.gradle/caches`. Ini konsisten dengan rekomendasi di atas, tetapi bukan bukti build berhasil.

### 2.3 Catatan AGP 9 built-in Kotlin

`[FAKTA]` Dari release notes & panduan migrasi AGP 9:
- Plugin `org.jetbrains.kotlin.android` tidak boleh diterapkan pada AGP 9.5+ dan akan error.
- `kotlin-kapt` tidak kompatibel; gunakan KSP atau `com.android.legacy-kapt`.
- `android.kotlinOptions` → `kotlin.compilerOptions`; `jvmTarget` default mengikuti `targetCompatibility`.
- Compose Compiler Gradle Plugin tetap plugin terpisah dari Kotlin (`org.jetbrains.kotlin.plugin.compose`), versi mengikuti versi Kotlin (2.5.0).

---

## 3. 16 KB Page Size — Implikasi untuk GrabYT

`[FAKTA]`
- AOSP mendukung perangkat 16 KB sejak Android 15. Aplikasi dengan library native harus di-rebuild/di-align ke 16 KB agar dapat dimuat; alignment ELF `PT_LOAD` pada library 64-bit harus kelipatan 16 KB (`0x4000`).
- Artefak `youtubedl-android` 0.18.1: library luar (`libffmpeg.so`, `libffprobe.so`, `libpython.so`, `libaria2c.so`, `libqjs.so`, dsb.) sudah `0x4000`, tetapi **di dalam payload zip FFmpeg** masih ada 5 library WebP dengan `0x1000` pada `arm64-v8a` dan `x86_64` (temuan sendiri, konsisten dengan issue #365).
- `libc++_shared.so` tidak disertakan sama sekali padahal dibutuhkan `librubberband.so` (temuan sendiri, konsisten dengan issue #369).

`[ASUMSI]` Konsekuensi praktis:
- Di perangkat berhalaman 4 KB, isu #365 tidak memicu linker abort (kecuali ada masalah lain); isu #369 tetap bisa membuat `libffmpeg.so` gagal link saat eksekusi FFmpeg.
- Di perangkat/emulator 16 KB, kemungkinan besar pemuatan FFmpeg gagal (fatal) sampai payload ditambal.
- Library eksternal yang dibutuhkan untuk FFmpeg (mis. `libc++_shared.so`) harus berada di direktori native lib aplikasi atau di path yang dicari linker; sekadar menaruhnya di folder hasil unzip belum tentu cukup tanpa `LD_LIBRARY_PATH`/penempatan yang benar.

`[REKOMENDASI]` Opsi mitigasi, berurutan dari paling murah:
1. **Blokir/verifikasi dulu di perangkat target nyata**: uji `FFmpeg.getInstance().init(...)` + `execute` satu perintah kecil (mis. `-version` atau merge) di arm64 4 KB dan 16 KB. Ini belum boleh dilakukan di riset ini.
2. **Tambal `ffmpeg` AAR secara lokal** (tanpa mengubah repo upstream): tambahkan `libc++_shared.so` dari NDK (ABI yang sesuai, 16 KB-aligned) ke `jniLibs/<abi>/`, dan ganti 5 library WebP di dalam `libffmpeg.zip.so` dengan build 16 KB-aligned. Ini memerlukan build NDK/FFmpeg atau mengambil library dari sumber tepercaya; belum diverifikasi.
3. **Fork `youtubedl-android`**: perbaiki `build.gradle.kts`/payload FFmpeg, naikkan versi, publikasikan ke Maven lokal/GitHub Packages. Paling berkelanjutan jangka panjang tetapi paling mahal.
4. **Hindari FFmpeg bila memungkinkan untuk video**: bila memilih progressive MP4 muxed (H.264/AAC) tanpa merge, sebagian alur tidak membutuhkan FFmpeg; tetapi audio MP3 dan penggabungan stream terpisah tetap butuh FFmpeg. Ini mengurangi eksposur, bukan menghilangkan.

---

## 4. Foreground Service `dataSync`

### 4.1 Deklarasi & izin

`[FAKTA]` Sumber: `developer.android.com/develop/background-work/services/fgs/{declare,launch,service-types,timeout}.md.txt` dan `behavior-changes-15`.

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" /> <!-- API 33+ runtime -->

<application>
    <service
        android:name=".download.DownloadService"
        android:exported="false"
        android:foregroundServiceType="dataSync" />
</application>
```

- Target API 34+: wajib izin `FOREGROUND_SERVICE_DATA_SYNC`; bila tidak ada saat promosi, sistem melempar `SecurityException`.
- `dataSync` cocok untuk "Data upload or download", "Local file processing", "Transfer data between a device and the cloud over a network". Runtime prerequisites: **tidak ada**.
- Promosi: `ServiceCompat.startForeground(service, id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)` (API < 29 pakai `0`/tanpa argumen tipe); notifikasi harus prioritas `PRIORITY_LOW` atau lebih tinggi. Jika tipe tidak dideklarasikan di manifest → `IllegalArgumentException`.

### 4.2 Batas waktu & `onTimeout`

`[FAKTA]` Aplikasi target API 35+ di Android 15+:
- `dataSync` dan `mediaProcessing` dibatasi total **6 jam per 24 jam**. Batas dihitung terpisah untuk tiap tipe dan dibagi oleh semua service tipe tersebut dalam satu aplikasi.
- Saat mencapai batas, sistem memanggil `Service.onTimeout(int startId, int fgsType)`. Service punya beberapa detik untuk memanggil `stopSelf()`; setelah `onTimeout`, service tidak lagi dianggap foreground; jika tidak berhenti, sistem melempar `RemoteServiceException` internal ("did not stop within its timeout").
- Timer di-reset saat pengguna membawa aplikasi ke foreground. Jika kuota 6 jam sudah habis, `startForegroundService()` untuk `dataSync` melempar `ForegroundServiceStartNotAllowedException` ("Time limit already exhausted for foreground service type dataSync") kecuali aplikasi di foreground.
- Uji: `adb shell am compat enable FGS_INTRODUCE_TIME_LIMITS <pkg>`; durasi bisa diubah via `adb shell device_config put activity_manager data_sync_fgs_timeout_duration <ms>`.

`[REKOMENDASI]` Implementasi `onTimeout(startId, fgsType)`: batalkan job berjalan dengan aman (simpan state antrean ke Room, tandai item sebagai `PAUSED/FAILED_TIMEOUT`), hentikan proses yt-dlp bila ada (`destroyProcessById`), tampilkan notifikasi "dijeda karena batas waktu", lalu `stopSelf(startId)` segera. Selain itu, desain unduhan harus tahan proses mati: setiap progres disimpan di Room dan file MediaStore `IS_PENDING` dibersihkan/dilanjutkan.

### 4.3 Pembatasan start & Android 16/17

`[FAKTA]`
- Target API 31+: dilarang memulai FGS dari background kecuali pengecualian (mis. aplikasi sedang foreground, aksi pengguna, FCM high-priority, exact alarm, dsb.). Karena GrabYT dipicu share sheet / tombol di Activity yang terlihat, start dari foreground Activity memenuhi pengecualian.
- Target API 35+: **tidak boleh** meluncurkan `dataSync` FGS dari receiver `BOOT_COMPLETED`.
- Android 16 (semua aplikasi): job yang berjalan bersamaan dengan FGS akan tunduk pada runtime quota job; berlaku untuk WorkManager/JobScheduler/DownloadManager. Untuk transfer data yang dimulai pengguna, docs menyarankan "user initiated data transfer jobs" (`uidt`) atau alternate API.
- Android 17: perubahan yang ditemukan terkait FGS adalah pembatasan background audio playback (FGS tanpa while-in-use harus punya exact alarm + `USAGE_ALARM`); tidak ada perubahan tambahan untuk `dataSync` di halaman behavior changes yang dibaca.
- Panduan docs untuk menghindari masalah timeout: implementasikan `onTimeout`; jaga total pemakaian `dataSync` ≤ 6 jam/24 jam; mulai `dataSync` hanya sebagai hasil interaksi pengguna langsung; pertimbangkan API alternatif seperti WorkManager.

### 4.4 Notifikasi

`[FAKTA]` Sumber: `developer.android.com/develop/ui/views/notifications/notification-permission`.
- API 33+ memiliki runtime permission `POST_NOTIFICATIONS` untuk notifikasi non-exempt, termasuk notifikasi FGS.
- Aplikasi **tidak** perlu meminta `POST_NOTIFICATIONS` untuk meluncurkan FGS, tetapi tetap wajib menyertakan notifikasi FGS saat start (sama seperti versi sebelumnya). Jika izin ditolak, notifikasi FGS tidak muncul di drawer (tetap terlihat di Task Manager); jadi jangan jadikan izin notifikasi sebagai syarat start service.
- Channel notifikasi (API 26+) harus dibuat sebelum start. Notifikasi FGS harus `ongoing`, prioritas `LOW`+.

### 4.5 FGS langsung vs WorkManager

`[FAKTA]` WorkManager mendukung long-running worker (>10 menit) via `setForeground`/`setForegroundAsync`, yang di baliknya menjalankan foreground service dengan `ForegroundInfo`; target API 34+ wajib menetapkan `foregroundServiceType` untuk long-running worker (mis. deklarasi `tools:node="merge"` pada `androidx.work.impl.foreground.SystemForegroundService`).

`[REKOMENDASI]` Arsitektur yang paling sesuai dengan design doc:
- **Antrean = Room** (`DownloadTask`: url, format, status, progress, fileUri, error, attempt, createdAt).
- **Eksekusi = satu `DownloadService` (`dataSync`)**: menerima perintah `enqueue/start/cancel`; memproses antrean berurutan (atau paralel terbatas), menjalankan `YoutubeDL.execute` di single-thread/IO dispatcher, memperbarui notifikasi progres, menangani `onTimeout`.
- **WorkManager hanya untuk pemulihan**: periodic work ringan untuk melanjutkan item `PENDING` yang tertinggal setelah proses mati/reboot (memeriksa batasan background start FGS — mulai FGS dari expedited/foreground work atau saat pengguna membuka aplikasi). Jangan mengandalkan WorkManager untuk memulai `dataSync` dari background tanpa pengecualian, dan jangan start `dataSync` dari `BOOT_COMPLETED`.
- Bila tidak ingin menulis FGS sendiri, alternatifnya long-running `CoroutineWorker` dengan `setForeground(ForegroundInfo(..., FOREGROUND_SERVICE_TYPE_DATA_SYNC))`; tetapi kontrol penuh atas timeout, cancel, dan engine lifecycle lebih mudah dengan Service eksplisit.

---

## 5. MediaStore — Menyimpan ke `Movies/GrabYT` dan `Music/GrabYT`

`[FAKTA]` Sumber: `developer.android.com/training/data-storage/shared/media.md.txt`.

- Koleksi media: video → `MediaStore.Video.Media` (folder umum `DCIM/`, `Movies/`, `Pictures/`); audio → `MediaStore.Audio.Media` (`Music/`, `Podcasts/`, `Ringtones/`, dll.). Di API 29+, gunakan `MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)` / `MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)`.
- API 29+: **tidak butuh izin storage** untuk menambah/mengubah media milik aplikasi sendiri, termasuk file yang ditulis ke koleksi MediaStore.
- API ≤ 28 (minSdk 24): butuh `WRITE_EXTERNAL_STORAGE` (runtime) untuk menulis ke shared storage; `WRITE_EXTERNAL_STORAGE` tidak berlaku lagi untuk API 29+ jika memilih scoped storage.
- Insert:
  ```kotlin
  val values = ContentValues().apply {
      put(MediaStore.Video.Media.DISPLAY_NAME, "judul.mp4")
      put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
      put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/GrabYT") // Movies/GrabYT
      put(MediaStore.Video.Media.IS_PENDING, 1)
  }
  val uri = resolver.insert(collection, values) ?: error("insert failed")
  resolver.openFileDescriptor(uri, "w")!!.use { pfd -> /* tulis file via FileOutputStream(pfd.fileDescriptor) */ }
  values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
  resolver.update(uri, values, null, null)
  ```
  Audio: koleksi `MediaStore.Audio.Media`, `RELATIVE_PATH = Environment.DIRECTORY_MUSIC + "/GrabYT"`, MIME `audio/mp4` (M4A) atau `audio/mpeg` (MP3).
- `IS_PENDING=1` memberi akses eksklusif selama penulisan; item tidak terlihat aplikasi lain/galeri sampai di-set 0.
- `RELATIVE_PATH` adalah **hint**; sistem bisa menyesuaikan (mis. menambah suffix jika nama bentrok). `DISPLAY_NAME` harus menyertakan ekstensi yang sesuai MIME.
- `MediaStore.Downloads` untuk file non-media; jangan dipakai untuk MP4/M4A/MP3.
- Untuk menghapus file milik sendiri: `resolver.delete(uri, null, null)` atau `ContentResolver.createDeleteRequest` (API 30+) untuk batch. Update metadata: `resolver.update(uri, values, null, null)`.
- Lokasi fisik file di scoped storage tidak boleh diasumsikan; akses lewat URI. Untuk `File`-based library seperti yt-dlp: unduh dulu ke direktori privat aplikasi (mis. `filesDir/downloads/<taskId>/`) lalu salin ke MediaStore dan hapus file sementara. Jangan memberi yt-dlp path di `Movies/GrabYT` secara langsung (tidak valid/tidak dimiliki di scoped storage).

`[ASUMSI]` Untuk minSdk 24, perlu dua jalur: API 29+ via MediaStore pending; API 24–28 via `Environment.getExternalStoragePublicDirectory(DIRECTORY_MOVIES)/GrabYT` + `WRITE_EXTERNAL_STORAGE` runtime permission + `MediaScannerConnection.scanFile`. Jika target perangkat dipastikan Android 10+, `minSdk` bisa dinaikkan (mis. 26/29) untuk menyederhanakan. Diskusikan dengan pemilik produk.

`[REKOMENDASI]` Format akhir: video MP4 (H.264 + AAC) → `Movies/GrabYT`; audio M4A (AAC) default atau MP3 (via FFmpeg) → `Music/GrabYT`. Simpan `uri` hasil insert di Room agar bisa di-update/dihapus. Jika proses gagal di tengah penulisan, hapus URI pending tersebut (best-effort) agar tidak menyisakan file tersembunyi.

---

## 6. yt-dlp & YouTube (2025–2026)

### 6.1 Versi & runtime

`[FAKTA]`
- Rilis stabil terbaru per 31 Des 2026: **yt-dlp 2026.12.12**, dipublikasikan `2026-12-13T00:16:44Z`, bukan prerelease. Aset `yt-dlp` (zipimport Unix executable): 3.080.686 byte. <https://github.com/yt-dlp/yt-dlp/releases/tag/2026.12.12>
- Riwayat rilis berdekatan: 2026.12.06, 2026.11.23, 2026.10.26, 2026.10.21, 2026.08.19.
- README & `pyproject.toml` master: Python yang didukung **3.11+**; paket EJS yang dipin `yt-dlp-ejs==0.9.0`.
- Binary `yt-dlp` 2026.12.12 yang diunduh dan diinspeksi memuat `yt-dlp-ejs` **0.9.0** (core.min.js 12.266 byte, lib.min.js 138.721 byte). Binary `yt-dlp` 2025.11.12 di dalam AAR 0.18.1 memuat `yt-dlp-ejs` **0.3.1**. Keduanya adalah zipimport yang dijalankan oleh Python 3.12.11 bawaan.
- `youtubedl-android` 0.18.1 menjalankan yt-dlp 2025.11.12 (rilis 2025-11-12); update resmi via `updateYoutubeDL()` mengunduh asset `yt-dlp` terbaru (3,08 MB) dari GitHub releases ke `noBackupFilesDir`, tanpa verifikasi hash/tanda tangan yang terlihat di kode.

`[ASUMSI]` Karena binary `yt-dlp` tetap zipimport Python dan Python bawaan 3.12.11 memenuhi syarat ≥3.11, update ke 2026.12.12 kompatibel secara versi Python. Risiko jangka panjang: suatu saat yt-dlp bisa menaikkan minimum Python (mis. 3.13) sebelum `youtubedl-android` memperbarui Python bawaannya; `ALREADY_UP_TO_DATE`/`DONE` tidak menjamin kompatibilitas penuh. Sertakan pengecekan `version()` setelah update dan siapkan fallback ke binary bawaan (mis. update disimpan di direktori terpisah dan bisa dihapus manual).

### 6.2 JavaScript runtime & EJS

`[FAKTA]` Sumber: README yt-dlp, `yt-dlp/wiki/EJS`, `yt-dlp/ejs`.
- Untuk YouTube, yt-dlp membutuhkan runtime JS eksternal + skrip `yt-dlp-ejs` (pengganti JSInterp/PhantomJS). Runtime yang didukung: Deno (default, ≥2.3.0, disarankan), Node (≥22.0.0), QuickJS/QuickJS-NG, Bun (deprecated, 1.2.11–1.3.14).
- QuickJS didukung mulai versi `2023-12-9`; semua QuickJS-NG didukung. Versi QuickJS sebelum `2025-4-26` (dan QuickJS-NG sebelum `0.12.0`) kekurangan optimasi sehingga eksekusi bisa memakan beberapa menit. QuickJS/NG membuat file sementara untuk setiap eksekusi EJS (TOCTOU potensial secara teori). Nama executable harus `qjs` atau path executable disebut di `--js-runtimes`.
- Opsi `--js-runtimes RUNTIME[:PATH]` dapat diulang; prioritas `deno` > `node` > `quickjs` > `bun`; hanya `deno` yang aktif default. `--no-js-runtimes` membersihkan daftar. `--remote-components {ejs:npm,ejs:github}` hanya dibutuhkan bila EJS tidak terbundel (mis. Deno/Bun dapat mengunduh dari npm; atau unduh dari GitHub).
- Untuk binary resmi (termasuk `yt-dlp` zipimport), `yt-dlp-ejs` sudah terbundel → tidak perlu `--remote-components`.
- **Kasus GrabYT:** wrapper 0.18.1 selalu menambahkan `--js-runtimes quickjs:<nativeLibraryDir>/libqjs.so`. QuickJS bawaan berstring `2025-04-26`, tepat di ambang optimasi minimum. Klien default YouTube di README (`player_client`): `tv_samsung,visionos`; `tv_samsung` dihilangkan bila tidak ada runtime JS.
- Issue #371 melaporkan biaya muat `libqjs.so` beberapa detik per request.

`[ASUMSI]` Dengan QuickJS 2025-04-26 + EJS yang terbundel di binary yt-dlp (0.3.1 bawaan atau 0.9.0 hasil update), solusi n-challenge YouTube seharusnya berfungsi tanpa runtime tambahan. Namun EJS 0.3.1 (2025.11.12) sudah tertinggal dari 0.9.0; memperbarui yt-dlp via updater juga memperbarui EJS karena keduanya satu binary.

### 6.3 PO Token, cookies, dan pembatasan YouTube

`[FAKTA]` Sumber: Wiki `PO Token Guide`, `Extractors`, README bagian `youtube`.
- YouTube secara bertahap mewajibkan PO Token. yt-dlp **tidak dapat membuat** PO Token; harus disediakan lewat extractor arg `po_token` atau plugin PO Token Provider.
- Kondisi saat ini (tabel wiki): `web` butuh token untuk Subs & GVS (hanya format SABR); `web_safari` GVS (HLS tidak butuh); `mweb` GVS; `tv` tidak butuh (tetapi semua format DRM bila cookies/premium guest dipakai); `tv_simply` GVS; `web_embedded` tidak butuh (hanya video embeddable); `android` GVS/Player; `android_vr` tidak butuh; `ios` GVS/Player.
- Rekomendasi wiki untuk masalah dengan klien default: gunakan klien `mweb` dengan PO Token + plugin (mis. `bgutil-ytdlp-pot-provider`) — plugin ini biasanya memerlukan runtime Node/Deno/server terpisah dan **tidak terbundel** di youtubedl-android.
- Tanpa PO Token, yt-dlp memakai klien yang tidak mewajibkan token secara default; beberapa format/fitur mungkin tidak tersedia. Dampak bila token hilang: format URL dapat HTTP 403 atau akun/IP diblokir.
- Cookies hanya diperlukan untuk konten yang butuh akun (playlist privat, age-restricted, members-only). Ekspor cookies lewat jendela private/incognito dan berhati-hati risiko ban akun. OAuth login tidak lagi didukung; gunakan cookies.
- Rate limit default: sesi guest ~300 video/jam; akun ~2000 video/jam.
- Argumen extractor: `youtube:player_client=...`, `youtube:po_token=CLIENT.CONTEXT+TOKEN,...`, `youtube:fetch_pot=auto|always|never`, `youtube:formats=missing_pot` untuk menampilkan format yang butuh PO Token.
- `--js-runtimes`/`--remote-components` tersedia di binary 2026.12.12 (README).

`[REKOMENDASI]` Untuk aplikasi pribadi tanpa cookies/plugin PT:
- Pakai default klien yt-dlp (jangan memaksa `web` yang hanya SABR); jika suatu saat default gagal, beri opsi lanjutan `player_client=mweb` + `po_token` manual di setelan tersembunyi (bukan fitur utama).
- Jangan mengandalkan `android`/`ios` tanpa token.
- Tampilkan pesan error yang jelas saat `exitCode != 0` (mis. "YouTube meminta verifikasi/PO Token; coba lagi nanti atau perbarui engine"), dan sediakan tombol update engine.
- Jangan simpan cookies secara default; bila ditambahkan nanti, simpan terenkripsi dan beri peringatan risiko akun.
- Batasi konkurensi (mis. 1–2 download sekaligus) agar tidak memicu rate limit.

### 6.4 Pemilihan format & post-processing

`[FAKTA]` Sumber: README yt-dlp `FORMAT SELECTION`.
- Default format selector: `bv*+ba/b` (best video + best audio, atau format gabungan terbaik). Merging/pasca-proses butuh `ffmpeg` + `ffprobe`; tanpa FFmpeg, default berubah menjadi `b/bv+ba` untuk stdout, dan merge tidak bisa.
- Contoh resmi MP4: `-f "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]"` (ditambah `/ bv*+ba/b` sebagai fallback di contoh lengkap). `-S "ext"` mengurutkan preferensi ekstensi (video: mp4 > mov > webm > flv; audio: m4a > aac > mp3).
- Preferensi codec bisa dengan `-S "vcodec:h264,acodec:m4a"` (nilai `avc`/`h264`, `mp4a`/`aac`).
- Audio saja: `-f ba` / `-f "ba[ext=m4a]/ba"` lalu `-x --audio-format mp3` (butuh FFmpeg untuk transcode); tanpa transcode, M4A (AAC) bisa diunduh langsung.
- Opsi berguna lain: `--no-playlist` (share satu video, bukan playlist), `--no-mtime`, `-o` template output, `--newline`/`--progress` untuk parsing progres, `--restrict-filenames`, `--no-part` (hindari file `.part` tersisa), `--no-continue` jika ingin unduh ulang bersih.

`[REKOMENDASI]` Selector video:
```
bv*[vcodec^=avc][ext=mp4]+ba[ext=m4a]/bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b
```
(atau lebih ringkas `bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b`, lalu `-S "vcodec:h264,acodec:m4a,ext:mp4:m4a"`).
Audio M4A: `-f "ba[ext=m4a]/ba" -x --audio-format m4a` (sebenarnya M4A tidak perlu transcode bila sudah AAC; `-x` tanpa `--audio-format` mengambil audio terbaik). Audio MP3: `-f ba -x --audio-format mp3 --audio-quality 0`.
Output sementara ke `filesDir/downloads/<taskId>/%(title).100s.%(ext)s`, lalu `getInfo` untuk metadata (`title`, `duration`, `thumbnail`, `uploader`) sebelum atau sesudah unduh. Nama file akhir dirapikan untuk MediaStore (`DISPLAY_NAME`) tanpa karakter kontrol.

**Catatan ukuran/format:** `VideoInfo.duration` bertipe `Int` (detik) dan `filesize`/`filesize_approx` bisa null; jangan andalkan `filesize` untuk estimasi progres jika tersedia `formats` (pilih format yang diprediksi terpilih). Progress callback (`progress: Float`) adalah persen; di multi-stream (video+audio) nilainya bisa tidak monoton.

---

## 7. Rekomendasi Arsitektur & Langkah Berikutnya

`[REKOMENDASI]` (belum diimplementasikan; ini hanya usulan untuk fase desain berikutnya)

1. **Toolchain & modul**
   - `gradle-9.6.0`, AGP 9.5.3, Kotlin 2.5.0 (built-in Kotlin + Compose plugin 2.5.0), KSP 2.3.16, Compose BOM 2026.12.00, Room 2.8.5, `compileSdk/targetSdk 37`, `minSdk 24` (atau 26/29 bila perangkat target jelas; lihat trade-off MediaStore di §5), JDK 17+ (mesin: 25).
   - Dependensi engine: `library:0.18.1`, `ffmpeg:0.18.1`, `aria2c` tidak diperlukan (unduhan HTTP biasa cukup).
   - `packaging { jniLibs { useLegacyPackaging = true } }` dan `android:extractNativeLibs="true"`; siapkan ABI filter (minimal `arm64-v8a`, opsional `armeabi-v7a`).

2. **Modul engine (pembungkus)**
   - Interface `DownloadEngine` agar mudah diganti (mis. nanti beralih ke yt-dlp-dart/youtubedl fork atau binary yt-dlp + Python sendiri): `prepare()`, `fetchInfo(url)`, `download(request, onProgress, processId)`, `cancel(processId)`, `engineVersion()`, `updateEngine()`.
   - Inisialisasi engine sekali (lazy, IO dispatcher); `FFmpeg.init` juga.
   - Update engine: `updateYoutubeDL(context, STABLE)` di IO; setelah selesai cek `version()`; tampilkan versi di layar Pengaturan.

3. **Antrean & service**
   - Room DB: tabel `download_task` (id, url, videoId, title, thumbnail, mode `VIDEO_MP4|AUDIO_M4A|AUDIO_MP3`, status `QUEUED|RUNNING|PAUSED|DONE|FAILED|CANCELED`, progress, eta, errorCode/errorMessage, outputUri, tempPath, createdAt, updatedAt).
   - `DownloadService : Service()` dengan `foregroundServiceType="dataSync"`; `onStartCommand` memanggil `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_DATA_SYNC)`, memproses antrean di coroutine IO; `onTimeout` membatalkan dengan rapi dan `stopSelf()`; `onDestroy` membunuh proses yt-dlp aktif.
   - Share sheet → Activity (atau langsung ke service dengan `startForegroundService` dari Activity yang terlihat) → enqueue + start service.
   - Room sebagai single source of truth untuk UI (Flow).

4. **Penyimpanan**
   - Unduh ke cache/files privat → insert MediaStore dengan `IS_PENDING=1`, `RELATIVE_PATH`, `MIME_TYPE` → salin → `IS_PENDING=0` → hapus file sementara → simpan `outputUri`.
   - API < 29: jalur legacy dengan izin `WRITE_EXTERNAL_STORAGE` (atau naikkan `minSdk`).

5. **Verifikasi yang wajib dilakukan saat implementasi (di luar riset ini)**
   - Build `assembleDebug` dengan toolchain di atas; catat apakah AGP 9.5.3 + KSP 2.3.16 + KGP 2.5.0 + Room 2.8.5 lolos tanpa error/warning.
   - Uji `FFmpeg` (merge + transcode MP3) pada perangkat/emulator arm64 4 KB dan 16 KB; jika gagal, eksekusi opsi mitigasi §3.
   - Uji `YoutubeDL.getInfo` dan `execute` dengan yt-dlp 2025.11.12 vs hasil update 2026.12.12 (anonim, tanpa cookies); ukur waktu muat `libqjs.so` dan waktu penyelesaian n-challenge.
   - Uji `dataSync` timeout dengan `adb shell am compat enable FGS_INTRODUCE_TIME_LIMITS app.grabyt` dan durasi yang dipersingkat; pastikan `onTimeout` → `stopSelf` → status Room benar.
   - Uji MediaStore insert/pending pada API 29, 33/34, dan 35+; verifikasi file muncul di `Movies/GrabYT` dan `Music/GrabYT` dan bisa diputar aplikasi lain.

---

## 8. Daftar Sumber Primer

Semua diakses 31 Desember 2026.

**youtubedl-android**
- Repo: <https://github.com/yausername/youtubedl-android> (tag `0.18.1`, commit `d725d5c`, `0611bd9`, `4e2bb8b`); rilis: <https://github.com/yausername/youtubedl-android/releases/tag/0.18.1>, `.../0.18.0`.
- Source API: `https://raw.githubusercontent.com/yausername/youtubedl-android/0.18.1/library/src/main/java/com/yausername/youtubedl_android/YoutubeDL.kt` (dan `YoutubeDLUpdater.kt`, `YoutubeDLRequest.kt`, `mapper/VideoInfo.kt`), `build.gradle.kts` masing-masing modul, README.
- Issues: <https://github.com/yausername/youtubedl-android/issues/365> (dibuka 2026-09-12), `/369` (2026-10-14), `/371` (2026-10-16), `/362` (README Python stale).
- Maven Central: <https://repo.maven.apache.org/maven2/io/github/junkfood02/youtubedl-android/> (`maven-metadata.xml`; `library`, `ffmpeg`, `aria2c`, `common` 0.18.1 AAR/POM).

**Android / Kotlin / Gradle**
- AGP 9.5 release notes: <https://developer.android.com/build/releases/agp-9-5-0-release-notes>
- AGP 9.6 release notes: <https://developer.android.com/build/releases/agp-9-6-0-release-notes>
- AGP 9.0 release notes (runtime dependency KGP/KSP): <https://developer.android.com/build/releases/agp-9-0-0-release-notes>
- Migrate to built-in Kotlin: <https://developer.android.com/build/migrate-to-built-in-kotlin>
- Migrate to KSP (catatan kompatibilitas AGP 9.0–9.5): <https://developer.android.com/build/migrate-to-ksp>
- JDK versions: <https://developer.android.com/build/jdks>
- Compose setup & dependencies: <https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler>
- Room release notes: <https://developer.android.com/jetpack/androidx/releases/room> (2.8.5, 9 Sep 2026; 2.8.0 minSdk 23)
- Google Maven: AGP `com.android.tools.build:gradle:9.5.3`; Compose BOM `androidx.compose:compose-bom:2026.12.00`; Room `2.8.5`.
- Kotlin 2.5.0: <https://kotlinlang.org/docs/whatsnew25.html>, <https://kotlinlang.org/docs/gradle-configure-project.html> (kompatibilitas Gradle/AGP).
- KSP: <https://kotlinlang.org/docs/ksp-quickstart.html>, rilis <https://github.com/google/ksp/releases/tag/2.3.15> (3 Des 2026), `.../2.3.16` (16 Des 2026).
- Gradle 9.6.0 compatibility: <https://docs.gradle.org/9.6.0/userguide/compatibility.html>.
- 16 KB page sizes: <https://developer.android.com/guide/practices/page-sizes>.
- Foreground services: <https://developer.android.com/develop/background-work/services/fgs/declare>, `.../launch`, `.../service-types`, `.../timeout`.
- Android 15 behavior changes: <https://developer.android.com/about/versions/15/behavior-changes-15>.
- Android 16 behavior changes (all apps): <https://developer.android.com/about/versions/16/behavior-changes-all>; target 16: `.../behavior-changes-16`.
- Android 17 behavior changes: <https://developer.android.com/about/versions/17/behavior-changes-17>, `.../behavior-changes-all`.
- `Service.onTimeout`: <https://developer.android.com/reference/android/app/Service#onTimeout(int,%20int)>.
- Notification runtime permission: <https://developer.android.com/develop/ui/views/notifications/notification-permission>.
- Shared media storage: <https://developer.android.com/training/data-storage/shared/media>.
- Long-running WorkManager workers: <https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/long-running>.

**yt-dlp**
- Repo & README: <https://github.com/yt-dlp/yt-dlp> (`README.md` master).
- Rilis terbaru: <https://github.com/yt-dlp/yt-dlp/releases/tag/2026.12.12> (13 Des 2026); aset `yt-dlp` 3.080.686 byte; berisi `yt-dlp-ejs` 0.9.0.
- Rilis 2025.11.12: <https://github.com/yt-dlp/yt-dlp/releases/tag/2025.11.12> (12 Nov 2025); aset `yt-dlp` 3.170.726 byte (dibundel di youtubedl-android 0.18.1 bersama `yt-dlp-ejs` 0.3.1).
- EJS wiki: <https://github.com/yt-dlp/yt-dlp/wiki/EJS>; repo <https://github.com/yt-dlp/ejs>.
- PO Token Guide: <https://github.com/yt-dlp/yt-dlp/wiki/PO-Token-Guide>.
- YouTube Extractor wiki: <https://github.com/yt-dlp/yt-dlp/wiki/Extractors>.
- `pyproject.toml`: <https://github.com/yt-dlp/yt-dlp/blob/master/pyproject.toml> (`requires-python = ">=3.11"`, `yt-dlp-ejs==0.9.0`).

---

## 9. Lampiran — Perintah Verifikasi yang Dipakai (tanpa build)

- Metadata GitHub: `curl -fsSL https://api.github.com/repos/yausername/youtubedl-android/releases | jq ...`, commit list, issue `365/369/371`.
- Maven metadata: `curl -fsSL https://repo.maven.apache.org/maven2/io/github/junkfood02/youtubedl-android/maven-metadata.xml`.
- AGP metadata: `curl -fsSL https://dl.google.com/dl/android/maven2/com/android/tools/build/gradle/9.5.3/gradle-9.5.3.{pom,module}`.
- Inspeksi AAR: unzip ke `/tmp/opencode/grabyt-research/inspect/<modul>/`; payload FFmpeg diekstrak ke `/tmp/opencode/grabyt-research/ffzip/<abi>/usr/lib/`.
- ELF: `readelf -lW <lib.so>` (alignment `PT_LOAD`), `readelf -dW <lib.so>` (`NEEDED`).
- Zipimport yt-dlp: `unzip -l ytdlp-2026.12.12.zipimport | grep -E 'yt_dlp/version.py|yt_dlp_ejs/'`; `unzip -p ... yt_dlp_ejs/_version.py`.
- Dokumen Android diunduh sebagai `.md.txt` dari `developer.android.com/...` dan disimpan di `/tmp/opencode/grabyt-research/`.
