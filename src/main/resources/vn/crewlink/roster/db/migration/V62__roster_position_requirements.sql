-- Kỹ năng tối thiểu để đảm nhiệm một vị trí (positions thuộc module employee nên chỉ lưu mã, không khóa ngoại); dùng cho gợi ý điều động.
CREATE TABLE roster_position_requirements (
    position_id UUID NOT NULL,
    skill_id UUID NOT NULL REFERENCES roster_skills (id),
    tenant_id UUID NOT NULL,
    min_level integer NOT NULL,
    PRIMARY KEY (position_id, skill_id),
    CONSTRAINT ck_roster_position_requirements_level CHECK (min_level BETWEEN 1 AND 5)
);
CREATE INDEX ix_roster_position_requirements_tenant ON roster_position_requirements (tenant_id, position_id);
