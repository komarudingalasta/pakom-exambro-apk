# V5.5 kandidat integrasi

Validasi Mode Kode melalui dialog sebelum penguncian. Pembatasan navigasi, kartu mode adaptif, penghapusan bridge keluar JavaScript dan penggantian PIN tetap dengan verifier PBKDF2 per sesi. Build menyertakan checksum debug dan pengujian JVM. Belum untuk ujian operasional.

Pengawas wajib mengatur PIN 8–12 angka dan menyimpannya dengan aman. Aplikasi tidak memverifikasi identitas orang yang membuat PIN. Setelah lima kegagalan ada jeda lokal 60 detik. Tidak ada reset dalam sesi. Sesi lama tanpa verifier tidak dilanjutkan. Jangan memperbarui aplikasi saat ujian berjalan.
