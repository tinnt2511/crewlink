/**
 * Tenant &amp; Tổ chức: pháp nhân (tenants), cây tổ chức có hiệu lực theo thời
 * gian (org_units / org_unit_versions), và công trình/địa điểm (work_sites).
 * <p>
 * Sprint 0: chỉ có schema và dữ liệu nền; chưa có API công khai — các module
 * khác tham chiếu org_unit_id / work_site_id như UUID thuần (FK ở tầng DB),
 * không qua entity Java, để giữ ranh giới module.
 */
package vn.crewlink.organization;
