# DataGuard

Brankas terenkripsi untuk catatan, password, kontak, foto, dan dokumen di ponsel Android Anda
sendiri. Tidak punya izin internet, jadi aplikasi ini tidak bisa mengirim data ke mana pun.

## Fitur

- Dibuka dengan sidik jari/wajah atau PIN/pola HP, dan terkunci setiap kali aplikasi ditinggalkan.
- Catatan, password (lihat, salin, pembuat password acak), kontak, foto, dan dokumen sampai 100 MB.
- Backup terenkripsi dengan kata sandi, yang bisa dipulihkan di HP lain.
- Pencarian, tempat sampah 30 hari, dan pemeriksa izin aplikasi lain.

## Cara kerja keamanannya

- Isi brankas dienkripsi AES-256-GCM dengan kunci acak. Kunci itu dibungkus kunci Android Keystore yang
  hanya bisa dipakai dalam 15 detik setelah pemilik HP lolos sidik jari atau kunci layar.
- Backup memakai kunci dari kata sandi Anda (PBKDF2-HMAC-SHA256, 600.000 putaran).
- Data yang rusak ditolak dan tidak pernah ditimpa dengan brankas kosong.

## Batasannya

- **Mematikan kunci layar HP menghancurkan kunci brankas.** Uninstall atau kehilangan HP juga
  menghilangkan isinya. Dalam semua kasus itu, hanya backup yang bisa menolong.
- Kata sandi backup yang lupa tidak bisa dipulihkan.
- Siapa pun yang tahu PIN HP Anda bisa membuka brankas.
- Dokumen selain gambar dibuka lewat aplikasi lain, yang bisa membaca isinya. Salinan sementaranya
  dihapus saat kembali ke DataGuard atau setelah 5 menit, atau saat DataGuard dibuka lagi kalau
  Android sempat menutupnya.
- Aplikasi tidak bisa mengunci aplikasi Kontak atau Galeri bawaan. Yang dilindungi adalah salinan di brankas.
- Pemeriksa izin menunjukkan akses yang dimiliki aplikasi. Ini bukan antivirus.

## Membangun

Butuh JDK 17 atau 21, Gradle 8.9 atau 8.14, dan Android SDK 34.

```
gradle :app:testDebugUnitTest :app:assembleDebug
gradle :app:assembleRelease    # ditandatangani bila ada keystore.properties
```

Simpan `keystore/` dan `keystore.properties` di tempat aman. Tanpa keduanya, versi baru tidak bisa
dipasang sebagai pembaruan.
