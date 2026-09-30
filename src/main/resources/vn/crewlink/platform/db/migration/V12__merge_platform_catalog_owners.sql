-- Chỉ đổi module owner; giữ nguyên code, default, UUID và mọi override tenant/user.
UPDATE setting_definitions SET module_name = 'platform'
WHERE module_name IN ('shared', 'setting', 'upgrade');

UPDATE permissions SET module_name = 'platform'
WHERE module_name IN ('shared', 'setting', 'upgrade');
