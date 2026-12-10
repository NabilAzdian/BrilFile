# BrilFile Android App (Reader & Converter)

Proyek lengkap aplikasi Android untuk membuka file (PDF, DOCX, PPTX, XLSX, TXT), konversi antar-format (PDF <-> DOCX, PPTX/XLSX/TXT -> PDF/DOCX), Merge PDF, dan Kompres PDF.

## Cara Build menjadi `brilfile.apk` Tanpa Android Studio (Via GitHub)
1. Ekstrak seluruh isi folder `BrilFile_Android_Project` ini.
2. Buat repositori baru di GitHub, lalu unggah semua file dan folder (termasuk folder tersembunyi `.github/workflows/build.yml`).
3. Buka tab **Actions** di repositori GitHub Anda, pilih workflow **Build BrilFile APK**, lalu tunggu sekitar 2-3 menit hingga centang hijau muncul.
4. Klik hasil build tersebut dan unduh artefak **`brilfile-apk`** yang berisi **`brilfile.apk`** siap instal di HP Android Anda.

## Cara Build Via Android Studio (PC)
1. Buka folder `BrilFile_Android_Project` menggunakan Android Studio.
2. Tunggu Gradle Sync selesai.
3. Klik menu **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
4. File **`brilfile.apk`** otomatis tersimpan di `app/build/outputs/apk/debug/brilfile.apk`.
