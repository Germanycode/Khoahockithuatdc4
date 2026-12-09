# Deep Tune

Nhạc tự sinh, điều biến biên độ theo nhịp não (Deep Work, Learning, Light Work, Relax, Meditate, Deep Sleep). App Android phát nhạc nền: tắt màn hình hay chuyển app nhạc vẫn chạy.

## Cài trên điện thoại

1. Mở trang **Releases** của kho này trên điện thoại, tải `DeepTune.apk` ở bản Deep Tune mới nhất.
2. Mở file, cho phép "Cài ứng dụng không rõ nguồn gốc" khi Android hỏi.
3. Mở Deep Tune, cho phép thông báo (để nhạc chạy nền).

Nếu máy (Xiaomi, Oppo, Samsung…) vẫn tắt nhạc khi khoá màn hình: vào Cài đặt > Pin > Deep Tune > chọn **Không hạn chế**.

## Build

Mỗi lần push lên nhánh `deep-tune`, GitHub Actions tự build APK và tạo bản phát hành mới.
Giao diện và bộ máy nhạc nằm ở `app/src/main/assets/index.html`.
