-- NULL cho dữ liệu cũ; lần upgrade đầu gắn owner và giữ nguyên id/quyền đã gán.
ALTER TABLE permissions ADD COLUMN module_name VARCHAR(100);
