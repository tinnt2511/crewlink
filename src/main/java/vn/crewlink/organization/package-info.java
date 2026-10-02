/**
 * Tenant &amp; Tổ chức: pháp nhân (tenants), cây tổ chức có hiệu lực theo thời
 * gian (org_units / org_unit_versions), và công trình/địa điểm (work_sites).
 * <p>
 * Public {@link vn.crewlink.organization.OrganizationQuery} chỉ cung cấp
 * snapshot tenant và geofence cần cho hợp đồng/chấm công. Các module khác
 * không truy cập entity hoặc repository trong organization.internal.
 */
package vn.crewlink.organization;
