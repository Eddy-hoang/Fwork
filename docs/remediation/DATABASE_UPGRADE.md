# Nâng cấp PostgreSQL

Compose dùng PostgreSQL 15. Khi database trống, Flyway chạy V1 tạo schema và V2 chuyển các refresh token trong storage thành SHA-256 digest. Hibernate sau đó kiểm tra mapping bằng `validate`. Với database có schema Hibernate cũ, Flyway yêu cầu baseline rõ ràng.

1. Tạo backup bằng `pg_dump -Fc`. Restore bằng `pg_restore --exit-on-error` vào database PostgreSQL cô lập. So sánh schema của bản restore với `backend/src/main/resources/db/migration/V1__baseline_postgresql.sql`, gồm các constraint và index. Ghi lại mọi schema drift trước khi tiếp tục.
2. Dùng Flyway CLI hoặc Maven plugin trỏ riêng tới bản restore và chạy `baseline` với `baselineVersion=1`. Dùng biến môi trường của Flyway để truyền credential. Khởi động backend bản mới, xác nhận V2 xuất hiện trong `flyway_schema_history`, health UP, số hàng token không đổi và refresh của phiên trước nâng cấp vẫn hoạt động.
3. Lên lịch dừng writer cũ trước V2 vì phiên bản cũ lưu và tra token trực tiếp. Dùng cùng các bước trên cho database đích đã được phê duyệt. Giữ backup riêng cho đến khi smoke sau rollout đạt.

Rollback image cũ qua ranh giới V2 cần kế hoạch phiên đăng nhập. Image cũ không tra được digest. Dùng bản backend tương thích V2 hoặc phục hồi backup theo runbook đã diễn tập. Phục hồi backup có thể làm mất các ghi sau thời điểm backup và cần quyết định của người vận hành.

V3 thêm bảng `ai_task_batches` để một lần bấm **Add all** có thể trả lại cùng kết quả khi request được gửi lại. Backend nhận header `Idempotency-Key` dạng UUID cho lần ghi có cột đích. Quá trình tạo task và lưu kết quả cùng commit. Giữ bản ghi của các lô còn có thể được retry khi lên kế hoạch retention.

Đọc lịch sử migration và trạng thái `/actuator/health` khi startup không thành công. Xác minh biến `JWT_SECRET` hợp lệ, JDBC URL, phiên bản PostgreSQL và quyền tạo hoặc cập nhật schema. Giữ Flyway clean tắt ngoài fixture.
