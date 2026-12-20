# Deep Tune

Nhạc tự sinh, điều biến biên độ theo nhịp não (Deep Work, Learning, Light Work, Relax, Meditate, Deep Sleep). App Android phát nhạc nền: tắt màn hình hay chuyển app nhạc vẫn chạy.

## Cài trên điện thoại

1. Mở trang **Releases** của kho này trên điện thoại, tải `DeepTune.apk` ở bản Deep Tune mới nhất.
2. Mở file, cho phép "Cài ứng dụng không rõ nguồn gốc" khi Android hỏi.
3. Mở Deep Tune, cho phép thông báo (để nhạc chạy nền).

Nếu máy (Xiaomi, Oppo, Samsung…) vẫn tắt nhạc khi khoá màn hình: vào Cài đặt > Pin > Deep Tune > chọn **Không hạn chế**.

## Trình phát hệ thống

Khi phát, app hiện thẻ trình phát nhạc chuẩn của Android (ảnh bìa theo chế độ, tên bản nhạc, nút Phát/Tạm dừng, Bài khác, Tắt). Thẻ này dùng chung cho thanh thông báo, màn hình khoá, tai nghe Bluetooth và đảo thông báo quanh camera trên Xiaomi HyperOS.

- Có cuộc gọi hay app khác phát âm thanh ngắn: nhạc tạm dừng rồi tự phát lại.
- App nhạc khác bắt đầu phát: Deep Tune dừng.
- Tháo tai nghe (AirPods, tai nghe Bluetooth hay có dây): nhạc dừng ngay để không phát ra loa. Đeo lại trong vòng 30 phút: nhạc tự phát tiếp. Nút chạm trên tai nghe cũng phát/tạm dừng được.
- Tạm dừng quá 60 phút thì thẻ tự tắt.

Trên Xiaomi, nếu không thấy đảo quanh camera: Cài đặt > Thông báo > Deep Tune, bật thông báo và "Thông báo nổi"; Cài đặt > Ứng dụng > Deep Tune, bật **Tự khởi động**.

## Build

Mỗi lần push lên nhánh `deep-tune`, GitHub Actions tự build APK và tạo bản phát hành mới.
Giao diện và bộ máy nhạc nằm ở `app/src/main/assets/index.html`.
