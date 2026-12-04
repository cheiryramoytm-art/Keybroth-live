# KEYBROTH Live (APK)

Setelah push ke `main`, GitHub Actions membangun APK otomatis (sekitar 5 menit).
Unduh di tab **Releases** (file `KEYBROTH-Live-vNOMOR.apk`), buka di tablet, izinkan "install dari sumber ini".

Memperbarui app: ganti `www/index.html` dengan `sesi-live.html` terbaru lalu push.
APK di-sign dengan keystore yang sama (`overrides/debug.keystore`), jadi bisa langsung menimpa versi lama tanpa uninstall.
Tombol Simpan di APK membuka menu Bagikan Android (pilih Simpan ke Files/Drive).

Sambung HP: di tab ketuk Sambung > Ini TAB, di HP ketuk Sambung > Ini HP. Kamera dipakai untuk memindai QR.

Halaman web (untuk HP tanpa install): https://cheiryramoytm-art.github.io/Keybroth-live/
HP cukup scan QR dari tab dengan kamera biasa. Aktifkan sekali: Settings > Pages > Source: GitHub Actions.
