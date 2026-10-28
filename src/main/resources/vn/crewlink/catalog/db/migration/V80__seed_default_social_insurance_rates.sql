-- Migration: V80__seed_default_social_insurance_rates.sql
-- Module: catalog
-- Bộ thành phần lương mẫu dùng tl_bhxh_nv / tl_bhxh_dn; tenant chưa nhập tham số pháp lý thì 100% phiếu lương lỗi.
-- Tỷ lệ BHXH/BHYT/BHTN mặc định cho mọi tenant hiện có; tenant mới được seed qua sự kiện TenantCreated.
INSERT INTO legal_parameter_versions (id, tenant_id, code, region_code, bracket_from, bracket_to, value, unit,
                                      effective_from, legal_reference, source_url)
SELECT gen_random_uuid(), t.id, d.code, '', -1, NULL, d.value, 'PERCENT', DATE '2024-07-01', d.reference,
       'https://thuvienphapluat.vn'
FROM tenants t
CROSS JOIN (VALUES
    ('SOCIAL_INSURANCE_EMPLOYEE_RATE', 10.5, 'Mặc định hệ thống: BHXH 8% + BHYT 1,5% + BHTN 1% (người lao động) - cần HR xác nhận'),
    ('SOCIAL_INSURANCE_EMPLOYER_RATE', 21.5, 'Mặc định hệ thống: BHXH 17,5% + BHYT 3% + BHTN 1% (doanh nghiệp) - cần HR xác nhận')
) AS d(code, value, reference)
WHERE NOT EXISTS (SELECT 1 FROM legal_parameter_versions l WHERE l.tenant_id = t.id AND l.code = d.code);
