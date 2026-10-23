-- Số người tối thiểu cần có trong một ô ca; 0 nghĩa là chưa đặt yêu cầu (không tính vào dự báo thiếu người).
ALTER TABLE roster_slots ADD COLUMN min_members integer NOT NULL DEFAULT 0;
ALTER TABLE roster_slots ADD CONSTRAINT ck_roster_slots_min_members CHECK (min_members BETWEEN 0 AND 100);
