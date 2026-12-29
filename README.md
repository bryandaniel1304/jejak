# Jejak — jurnal jalan pribadi

Aplikasi Android pribadi untuk mencatat perjalanan otomatis, navigasi belokan-demi-belokan, pengisian bensin, dan kartu Flazz di satu tempat.
Peta, pencarian tempat, nama tempat, dan rute memakai **Google Maps Platform** (Maps SDK for Android, Places API (New), Geocoding API, Routes API v2). Jika API key tidak tersedia, aplikasi otomatis jatuh ke OpenStreetMap/Nominatim/OSRM sebagai cadangan.
Semua data tersimpan lokal di HP (`filesDir`), tanpa akun dan tanpa cloud.

## Fitur

- **Auto-track tanpa tombol mulai** — service foreground selalu aktif (`AutoTrackService`): saat diam ia mengawasi lokasi dengan interval hemat baterai; begitu HP benar-benar bergerak, perjalanan dimulai sendiri dan merekam pada kecepatan jalan (1 dtk / 1,5 m). Jika HP tidak bergerak berarti selama **15 menit**, perjalanan disimpan otomatis dan perekam kembali ke mode diam; pergerakan berikutnya memulai perjalanan baru. Mulai lagi otomatis setelah reboot (`BootReceiver`), notifikasi status tanpa aksi manual.
- **Navigasi seperti aplikasi peta** — cari tempat (Nominatim) → rute OSRM langsung dihitung → "Mulai navigasi": banner instruksi berikutnya + jarak ("Belok kanan ke Jalan X dalam 250 m"), sisa jarak, sisa waktu, ETA, kamera mengikuti posisi asli + heading-up (bisa diubah ke utara), garis rute sisa vs sudah dilwati, deteksi keluar rute → hitung ulang otomatis, deteksi tiba di tujuan. Destination otomatis dikaitkan ke perjalanan yang sedang direkam.
- **Android Auto / Android Automotive** — `JejakCarAppService` (Android for Cars App Library, kategori `NAVIGATION`): layar mobil menggambar tile OpenStreetMap asli, rute, posisi, dan banner instruksi; mengirim metadata langkah, ETA & tujuan lewat `NavigationManager` (untuk cluster/HUD). Tujuan diketik dari HP, lalu mulai navigasi; layar mobil mengikuti otomatis.
- **Beranda** — status auto-track (diam / sedang merekam), lokasi asli (koordinat, akurasi, umur fix, nama tempat), ringkasan hari ini (jarak, bensin, saldo Flazz), grafik jarak 7 hari, perjalanan terbaru.
- **Peta** — Google Maps (Maps SDK, termasuk overlay lalu lintas), pencarian tempat via Google Places, ketuk hasil → rute Google Routes langsung, ketuk lama peta → titik tujuan dengan reverse geocode Google, kontrol zoom/lokasi, atribusi Google Maps. Rute tol menampilkan tarif Gol I per ruas (label harga di peta + rincian di lembar rute); saat navigasi melewati gerbang tol, tarif otomatis dicatat sebagai tap Flazz kategori Tol dan saldo Flazz langsung berkurang (logika lokal, tanpa sinkronisasi kartu).
- **Riwayat** — filter Semua / Hari ini / 7 hari / Bulan ini, total jarak, waktu, biaya terkait, detail perjalanan: peta track, statistik, profil kecepatan, biaya terkait, catatan.
- **Uang: kiri Bensin, kanan Flazz** — tab **Bensin** khusus pengisian bahan bakar (Pertalite, Pertamax, Pertamax Turbo, Solar, Dexlite, Lainnya) dengan total harian/bulanan per jenis; tab **Flazz** untuk ledger manual kartu Flazz (top up, tap per kategori, saldo otomatis; tap tercermin sebagai pengeluaran Flazz dan tidak tercampur ke total bensin).
- **Tema** — Material 3, warm editorial (paper/ink/teal/coral/gold), font Lora + Plus Jakarta Sans, dukungan mode gelap, edge-to-edge, target sentuh ≥ 48 dp.

## Sumber data (semua nyata)

| Data | Sumber |
| --- | --- |
| Lokasi & kecepatan | Sensor GPS perangkat via `LocationManager` (fused/GPS/network) |
| Tile peta (HP & detail perjalanan) | Google Maps SDK for Android (`play-services-maps`) |
| Cari tempat | Google Places API (New) `places:searchText` |
| Nama tempat (reverse geocode) | Google Geocoding API |
| Rute berkendara + langkah | Google Routes API v2 `computeRoutes` |
| Layar Android Auto | Tile OpenStreetMap di permukaan mobil; rute/langkah dari Google Routes |
| Cadangan tanpa key | Nominatim + OSRM (OpenStreetMap) |
| Bensin & Flazz | Input manual pengguna (Flazz tidak punya API publik) |
| Tarif tol | Katalog tarif Gol I lokal untuk ruas umum Indonesia + fallback Rp/km dari Profil; `travelAdvisory.tollInfo` Google dipakai bila tersedia |

### Konfigurasi API key Google Maps

Tambahkan ke `local.properties` (tidak disimpan di source control):

```
GOOGLE_MAPS_API_KEY=your_key_here
```

Gradle menyuntikkan key ke `AndroidManifest.xml` (`com.google.android.geo.API_KEY`) dan `BuildConfig.GOOGLE_MAPS_API_KEY`.
Aktifkan di Google Cloud Console: **Maps SDK for Android**, **Places API (New)**, **Geocoding API**, **Routes API**.
Disarankan membatasi API key ke Android app `app.jejak` + SHA-1 signing key.

Tidak ada data palsu atau simulasi. Filter noise di `TripRecorder`: tolak fix akurasi > 40 m (termasuk fix pertama), abaikan gerakan < 3 m, tolak lompatan > 320 km/j, tidak menghitung jarak lintas jeda > 120 detik, tolak fix basi > 30 menit.

## Izin

- `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` — wajib untuk auto-track, peta, navigasi.
- `ACCESS_BACKGROUND_LOCATION` — dideklarasikan agar layanan lokasi tetap andal saat aplikasi di latar belakang; di Android 11+ bisa diizinkan lewat Pengaturan → Aplikasi → Jejak → Lokasi → "Sepanjang waktu".
- `POST_NOTIFICATIONS` — notifikasi status auto-track.
- `RECEIVE_BOOT_COMPLETED` — menyalakan auto-track lagi setelah HP restart.
- `androidx.car.app.NAVIGATION_TEMPLATES` & `androidx.car.app.ACCESS_SURFACE` — untuk Android Auto.

## Android Auto

1. Pasang Android Auto di HP, aktifkan **Mode pengembang** (ketuk versi Android Auto 10×) dan centang **Sumber tidak dikenal**.
2. Sambungkan HP ke head unit (USB) atau jalankan Desktop Head Unit (`adb forward tcp:5277 tcp:5277`, `./desktop-head-unit`).
3. Di layar mobil buka peluncur aplikasi → **Jejak** → peta lokasi asli tampil.
4. Ketik tujuan di aplikasi Jejak pada HP → pilih rute → **Mulai navigasi**; layar mobil langsung menampilkan peta, rute, dan instruksi belokan. Tombol **Akhiri** di layar mobil menghentikan navigasi (perekaman otomatis tetap jalan).

## Catatan Google Maps

- Versi ini sudah memakai Google Maps SDK + Google Places + Google Geocoding + Google Routes v2; tidak ada tile OSM di peta utama HP.
- Navigasi belokan-demi-belokan di layar HP memakai mesin `NavigationEngine` Jejak di atas geometri & langkah Google Routes.
- Navigasi turn-by-turn penuh + peta Google di Android Auto membutuhkan **Navigation SDK for Android** (lisensi terpisah, berbayar, harus diaktifkan/daftar ke Google) — belum dipasang.

## Build & tes

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon
```

- `minSdk 26`, `targetSdk 35`, Kotlin 2.0.21, Compose BOM 2024.12.01, play-services-maps 19.0.0, Android for Cars App Library 1.4.0, osmdroid 6.1.20 (fallback/auto), OkHttp, kotlinx.serialization.
- Unit test (119): format angka/waktu, parsing Nominatim/OSRM fallback, parsing Google Places/Geocoding/Routes + polyline, aturan perekam, kebijakan auto-track (15 menit diam), mesin navigasi (instruksi, jarak, keluar rute, tiba), saldo Flazz & statistik bensin, deteksi ruas tol + tarif + pemicu potong otomatis.

## Struktur singkat

```
app/src/main/java/app/jejak/
├── JejakApp.kt, MainActivity.kt
├── car/            JejakCarAppService, CarMapRenderer, CarTileCache
├── data/           Models, Format, RouteParsing, MapServices, TripRecorder, JejakStore, Stats,
│                   Navigation (engine + state), AutoTrackPolicy
├── location/       LocationController (fix asli + reverse geocode throttle)
├── navigation/     NavigationController (guidance, rerouting, arrival)
├── service/        AutoTrackService (auto-track foreground), BootReceiver
├── viewmodel/      JejakViewModel
└── ui/             theme, components, navigation, screens (Home, Map, Money, Trips, TripDetail)
```
