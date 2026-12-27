# DataGuard

Aplikasi Android untuk mengamankan data pribadi di ponsel **Anda sendiri** dari
siapa pun yang mencoba mengaksesnya — orang yang memegang HP, pencuri, atau
aplikasi lain. Semua data disimpan dalam **brankas terenkripsi** yang hanya bisa
dibuka dengan biometrik atau kunci layar perangkat.

> Aplikasi ini melindungi data milik pemilik perangkat. Ia tidak memata-matai,
> tidak mengambil data orang lain, dan **tidak punya izin internet** — data tidak
> bisa keluar dari perangkat.

## Yang sudah ada (MVP Tahap 1)

- **Kunci biometrik** (sidik jari / wajah) dengan fallback PIN/pola perangkat.
  Aplikasi terkunci otomatis setiap kali masuk ke background.
- **Enkripsi AES-256-GCM** dengan kunci di **Android Keystore** (kunci tidak bisa
  diekspor; tetap aman walau file aplikasi dibongkar).
- **Blokir screenshot** dan sembunyikan dari layar recent apps (`FLAG_SECURE`).
- Brankas untuk **catatan, password, dan kontak**.
- **Impor kontak** ke dalam brankas (izin diminta hanya saat ditekan; sekali baca,
  tidak ada sinkronisasi latar belakang).
- Tanpa izin `INTERNET`; cloud backup & device-transfer dimatikan.

## Rencana berikutnya

- Tahap 1b: impor **foto & dokumen** ke brankas (blob terenkripsi per file).
- Tahap 2: **pemindai privasi** (daftar izin berbahaya tiap aplikasi).
- Tahap 3: **anti-maling** (alarm, kunci & hapus jarak jauh) — butuh server.

## Cara menjalankan

Butuh **Android Studio** (Koala / 2024.1 ke atas) dan JDK 17.

1. Buka folder ini di Android Studio (`File > Open`).
2. Saat diminta, izinkan pembuatan **Gradle wrapper**, atau jalankan di terminal
   dari root proyek: `gradle wrapper --gradle-version 8.9`.
3. SDK Manager: pastikan **Android 14 (API 34)** dan **Build-Tools 34** terpasang.
4. Sambungkan HP (USB debugging) atau emulator, lalu **Run**.
5. Agar kunci biometrik aktif, HP harus sudah punya **kunci layar** (PIN/sidik jari).

## Struktur

```
app/src/main/java/com/dataguard/vault/
  MainActivity.kt            # satu activity; kunci saat background; FLAG_SECURE
  security/CryptoManager.kt  # enkripsi AES-GCM berbasis Keystore
  security/BiometricGate.kt  # prompt biometrik / kunci perangkat
  data/VaultModels.kt        # model item brankas
  data/VaultStore.kt         # index terenkripsi + blob file
  data/ContactsImporter.kt   # baca kontak sekali, atas izin pengguna
  ui/                        # layar Compose
```

## Batas keamanan yang jujur

- Tanpa **root**, Android tidak mengizinkan satu aplikasi "mengunci" aplikasi
  bawaan (Kontak, Galeri). Pendekatan di sini: simpan **salinan terenkripsi** di
  dalam brankas. Jangan root HP demi fitur ini — root justru menurunkan keamanan.
- Kalau master key dihapus (mis. kunci layar dihapus total pada sebagian
  perangkat), data brankas tidak bisa dipulihkan. Itu memang sifat enkripsi.
