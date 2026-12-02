# DocuScan Pro — Aplikasi Pemindai Dokumen Android (Original & Open)

Aplikasi Android Native (**Kotlin + Jetpack Compose + Material 3**) yang dibangun 100% dari nol dengan fitur lengkap pemindai dokumen profesional, bekerja **offline**, tanpa iklan, tanpa langganan, dan tanpa watermark paksa.

---

## Fitur Utama

1. **Smart Document Scanner (ML Kit Full Mode)**
   - Deteksi tepi dokumen otomatis, koreksi perspektif, hapus bayangan/noda, scan multi-halaman hingga 50 halaman, serta import foto dari galeri.
2. **Editor Halaman, Filter Jernih Ultra & Koreksi Perspektif Manual 4-Sudut**
   - 8 Filter Dokumen: **Asli**, **Jernih Ultra** (*Flat-Field Illumination Normalization + Penghapus Bayangan + Penajam Unsharp Mask*), **Hapus Bayangan**, **Warna Tajam**, **Cerahkan**, **Abu-abu**, **Hitam Putih (Adaptive Threshold)**, dan **Hemat Tinta**.
   - Tombol **1-Tap Jernih Ultra** di detail dokumen untuk memperjelas seluruh halaman sekaligus.
   - Penyesuaian manual **Kecerahan**, **Kontras**, **Saturasi**, **Putar 90°**, serta **Crop Perspektif 4-Sudut** interaktif (`Matrix.setPolyToPoly`).
3. **Mode Buku (2 Halaman Otomatis)**
   - Pindai 1 bentangan buku terbuka, otomatis dipotong menjadi 2 halaman berurutan (kiri & kanan) dan ditingkatkan kualitasnya dengan **Jernih Ultra**.
4. **Toolkit PDF Profesional (PDFBox-Android)**
   - Ekspor PDF multi-halaman dengan pilihan ukuran kertas (**Auto**, **A4**, **Letter**, **Legal**), kualitas & kompresi, nomor halaman, **Watermark diagonal kustom**, dan **Password Enkripsi AES-128**.
   - **Gabung PDF (Merge)**, **Pisah PDF (Split)** berdasarkan rentang halaman, **Kompres PDF**, **Kunci PDF**, **Watermark PDF**, dan **Import PDF** menjadi dokumen yang dapat diedit.
5. **OCR Offline & Ekspor Word (`.docx`) / Excel (`.xlsx`)**
   - Ekstrak teks dari 1 halaman atau seluruh dokumen secara offline menggunakan **Google ML Kit Text Recognition**.
   - Edit teks, salin, bagikan, atau ekspor ke **`.txt`**, **Microsoft Word (`.docx`)**, dan **Microsoft Excel (`.xlsx`)** asli.
   - Konversi langsung **PDF ke Word (`.docx`)** (otomatis menggunakan OCR jika PDF berupa gambar hasil scan).
6. **Mode Scan KTP / ID Card 2 Sisi**
   - Pindai sisi depan & belakang kartu identitas lalu susun otomatis ke dalam 1 lembar A4 proporsional, dilengkapi opsi watermark keamanan anti-penyalahgunaan.
7. **Tanda Tangan Digital (e-Sign)**
   - Gambar tanda tangan langsung di layar (pilihan warna tinta & ketebalan), simpan sebagai koleksi PNG transparan, lalu geser & atur ukurannya di atas dokumen.
8. **Scan QR & Barcode + Riwayat**
   - Pemindai kamera langsung (CameraX + ML Kit Barcode Scanning) dengan tombol salin & buka tautan.
9. **Manajemen Dokumen & Keamanan**
   - Pencarian cepat berdasarkan judul **dan teks hasil OCR**, tampilan Daftar/Grid, Folder berwarna, Favorit, Sampah (pulihkan/hapus permanen), Tema Terang/Gelap/Sistem, dan **Kunci Aplikasi (Biometrik / PIN)**.

---

## Cara Build Menjadi File `.apk`

### Opsi 1: Menggunakan Android Studio (Lokal di PC)
1. Instal **Android Studio** (Koala / Ladybug / Meerkat atau lebih baru).
2. Buka Android Studio → pilih **Open** → arahkan ke folder `DocuScanPro`.
3. Tunggu Gradle selesai menyinkronkan dependensi (pastikan internet aktif saat sinkronisasi pertama).
4. Klik menu **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
5. File APK akan tersedia di:
   `app/build/outputs/apk/debug/app-debug.apk`
6. Salin file `.apk` ke HP Android Anda dan instal.

### Opsi 2: Build Otomatis di Cloud via GitHub Actions (Tanpa Instal Android Studio)
Proyek ini sudah menyertakan workflow otomatis di `.github/workflows/build-apk.yml`:
1. Buat repository baru di GitHub.
2. Upload/push seluruh isi folder `DocuScanPro` ke branch `main`.
3. Buka tab **Actions** di repository GitHub Anda → tunggu workflow **Build DocuScan Pro APK** selesai (±2–4 menit).
4. Klik hasil build → unduh artifact **DocuScanPro-debug-apk** berisi file `app-debug.apk` yang siap diinstal di HP Android.
