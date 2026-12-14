-- Apply after 20261214_equipment_placements.sql. Drafts stay in IndexedDB.
BEGIN;
ALTER TABLE equipment ADD COLUMN IF NOT EXISTS manufacturer varchar(255);
ALTER TABLE equipment ADD COLUMN IF NOT EXISTS model varchar(255);
ALTER TABLE equipment ADD COLUMN IF NOT EXISTS category varchar(255);
ALTER TABLE exercise ADD COLUMN IF NOT EXISTS movement_pattern varchar(255);
ALTER TABLE equipment_placements ADD COLUMN IF NOT EXISTS asset_tag varchar(255);
-- Preserve legacy coordinates on first upgrade.
INSERT INTO equipment_placements (equipment_id,copy_number,floor_plan_id,floor_x,floor_y)
SELECT e.id,1,e.floor_plan_id,e.floor_x,e.floor_y FROM equipment e
JOIN floor_plans f ON f.id=e.floor_plan_id AND e.gym_id=f.gym_id
WHERE e.floor_x IS NOT NULL AND e.floor_y IS NOT NULL AND NOT e.deleted
AND NOT EXISTS (SELECT 1 FROM equipment_placements p WHERE p.equipment_id=e.id)
ON CONFLICT DO NOTHING;
COMMIT;
