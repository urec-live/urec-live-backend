-- Apply once to an existing database (Neon and prod); it needs no particular backend version.
-- Corrects the drawing of two floors (evacuation plans, checked against photos). No machine moves, and no other area or floor changes.
-- Level 4: the running track in the gym wing, the Fitness area inside it, the two openings beside it and the stairs east of it go to
-- where they really are. Until then, 11 machines that stand beside the track lie on the drawn one.
-- Level 5: the restroom's east wall. Until then, the dumbbell rack in front of that wall lies in the drawn restroom.
-- New databases get these drawings from src/main/resources/venue/urec-floors.json. An existing one needs this file once.
-- It does everything or nothing, is harmless to run twice, and stops if somebody edited one of the 6 areas.
DO $do$
DECLARE r record; pos int; found_points jsonb; moved int := 0;
BEGIN
  PERFORM 1 FROM floor_plans WHERE name IN ('Level 4', 'Level 5') AND active ORDER BY id FOR UPDATE;
  FOR r IN SELECT * FROM (VALUES
    -- the running track in the gym wing
    ('Level 4', 'l4-track-3',
     '[{"x": 1644.0, "y": 140.0}, {"x": 1970.0, "y": 140.0}, {"x": 2214.0, "y": 180.0}, {"x": 2306.0, "y": 218.0}, {"x": 2370.0, "y": 296.0}, {"x": 2394.0, "y": 520.0}, {"x": 2350.0, "y": 630.0}, {"x": 2230.0, "y": 688.0}, {"x": 2010.0, "y": 706.0}, {"x": 1788.0, "y": 678.0}, {"x": 1626.0, "y": 768.0}, {"x": 1628.0, "y": 700.0}, {"x": 1782.0, "y": 616.0}, {"x": 2004.0, "y": 634.0}, {"x": 2202.0, "y": 608.0}, {"x": 2264.0, "y": 548.0}, {"x": 2278.0, "y": 434.0}, {"x": 2246.0, "y": 302.0}, {"x": 2154.0, "y": 242.0}, {"x": 1974.0, "y": 204.0}, {"x": 1642.0, "y": 208.0}]'::jsonb,
     '[{"x": 1642.0, "y": 158.0}, {"x": 1668.0, "y": 148.0}, {"x": 1694.0, "y": 128.0}, {"x": 1720.0, "y": 102.0}, {"x": 1746.0, "y": 82.0}, {"x": 1772.0, "y": 74.0}, {"x": 1804.0, "y": 78.0}, {"x": 2252.0, "y": 152.0}, {"x": 2294.0, "y": 164.0}, {"x": 2332.0, "y": 188.0}, {"x": 2362.0, "y": 222.0}, {"x": 2384.0, "y": 262.0}, {"x": 2394.0, "y": 304.0}, {"x": 2392.0, "y": 350.0}, {"x": 2342.0, "y": 652.0}, {"x": 2330.0, "y": 696.0}, {"x": 2306.0, "y": 734.0}, {"x": 2272.0, "y": 766.0}, {"x": 2232.0, "y": 788.0}, {"x": 2188.0, "y": 798.0}, {"x": 2142.0, "y": 796.0}, {"x": 1770.0, "y": 736.0}, {"x": 1736.0, "y": 730.0}, {"x": 1704.0, "y": 728.0}, {"x": 1674.0, "y": 732.0}, {"x": 1646.0, "y": 744.0}, {"x": 1626.0, "y": 786.0}, {"x": 1626.0, "y": 720.0}, {"x": 1650.0, "y": 684.0}, {"x": 1676.0, "y": 666.0}, {"x": 1704.0, "y": 662.0}, {"x": 1736.0, "y": 664.0}, {"x": 1770.0, "y": 670.0}, {"x": 2156.0, "y": 732.0}, {"x": 2188.0, "y": 734.0}, {"x": 2220.0, "y": 722.0}, {"x": 2246.0, "y": 704.0}, {"x": 2266.0, "y": 676.0}, {"x": 2278.0, "y": 646.0}, {"x": 2328.0, "y": 334.0}, {"x": 2328.0, "y": 304.0}, {"x": 2320.0, "y": 274.0}, {"x": 2300.0, "y": 248.0}, {"x": 2276.0, "y": 228.0}, {"x": 2246.0, "y": 218.0}, {"x": 1804.0, "y": 146.0}, {"x": 1772.0, "y": 144.0}, {"x": 1746.0, "y": 154.0}, {"x": 1720.0, "y": 172.0}, {"x": 1694.0, "y": 196.0}, {"x": 1668.0, "y": 216.0}, {"x": 1642.0, "y": 226.0}]'::jsonb),
    -- Fitness, up to the inner line of the track
    ('Level 4', 'l4-fitness',
     '[{"x": 1642.0, "y": 208.0}, {"x": 1974.0, "y": 204.0}, {"x": 2154.0, "y": 242.0}, {"x": 2246.0, "y": 302.0}, {"x": 2278.0, "y": 434.0}, {"x": 2264.0, "y": 548.0}, {"x": 2202.0, "y": 608.0}, {"x": 2004.0, "y": 634.0}, {"x": 1782.0, "y": 616.0}, {"x": 1628.0, "y": 700.0}]'::jsonb,
     '[{"x": 1642.0, "y": 226.0}, {"x": 1668.0, "y": 216.0}, {"x": 1694.0, "y": 196.0}, {"x": 1720.0, "y": 172.0}, {"x": 1746.0, "y": 154.0}, {"x": 1772.0, "y": 144.0}, {"x": 1804.0, "y": 146.0}, {"x": 2246.0, "y": 218.0}, {"x": 2276.0, "y": 228.0}, {"x": 2300.0, "y": 248.0}, {"x": 2320.0, "y": 274.0}, {"x": 2328.0, "y": 304.0}, {"x": 2328.0, "y": 334.0}, {"x": 2278.0, "y": 646.0}, {"x": 2266.0, "y": 676.0}, {"x": 2246.0, "y": 704.0}, {"x": 2220.0, "y": 722.0}, {"x": 2188.0, "y": 734.0}, {"x": 2156.0, "y": 732.0}, {"x": 1770.0, "y": 670.0}, {"x": 1736.0, "y": 664.0}, {"x": 1704.0, "y": 662.0}, {"x": 1676.0, "y": 666.0}, {"x": 1650.0, "y": 684.0}, {"x": 1626.0, "y": 720.0}]'::jsonb),
    -- the opening inside the track
    ('Level 4', 'l4-void-2',
     '[{"x": 2212.0, "y": 392.0}, {"x": 2338.0, "y": 412.0}, {"x": 2320.0, "y": 532.0}, {"x": 2194.0, "y": 512.0}]'::jsonb,
     '[{"x": 2230.0, "y": 424.0}, {"x": 2310.0, "y": 436.0}, {"x": 2292.0, "y": 548.0}, {"x": 2210.0, "y": 536.0}]'::jsonb),
    -- the opening outside the track
    ('Level 4', 'l4-void-3',
     '[{"x": 2364.0, "y": 414.0}, {"x": 2480.0, "y": 432.0}, {"x": 2466.0, "y": 526.0}, {"x": 2350.0, "y": 508.0}]'::jsonb,
     '[{"x": 2378.0, "y": 444.0}, {"x": 2464.0, "y": 458.0}, {"x": 2446.0, "y": 574.0}, {"x": 2360.0, "y": 560.0}]'::jsonb),
    -- the stairs east of the track
    ('Level 4', 'l4-stairs-3',
     '[{"x": 2382.0, "y": 300.0}, {"x": 2534.0, "y": 324.0}, {"x": 2526.0, "y": 380.0}, {"x": 2374.0, "y": 358.0}]'::jsonb,
     '[{"x": 2414.0, "y": 296.0}, {"x": 2546.0, "y": 318.0}, {"x": 2536.0, "y": 386.0}, {"x": 2402.0, "y": 364.0}]'::jsonb),
    -- the restroom: its east wall, 1.3 to 1.5 m further west
    ('Level 5', 'l5-restroom',
     '[{"x": 1870.0, "y": 206.0}, {"x": 2028.0, "y": 232.0}, {"x": 2010.0, "y": 340.0}, {"x": 1852.0, "y": 316.0}]'::jsonb,
     '[{"x": 1870.0, "y": 206.0}, {"x": 1997.0, "y": 233.0}, {"x": 1984.0, "y": 337.0}, {"x": 1852.0, "y": 316.0}]'::jsonb)
  ) v (floor, id, was, goes) LOOP
    IF (SELECT count(*) FROM floor_plans WHERE name = r.floor AND active) <> 1 THEN
      RAISE EXCEPTION 'Nothing was changed: there is no floor %, or more than one.', r.floor;
    END IF;
    SELECT a.n - 1, a.area->'points' INTO pos, found_points FROM floor_plans f, jsonb_array_elements(f.layout->'areas') WITH ORDINALITY a (area, n)
      WHERE f.name = r.floor AND f.active AND a.area->>'id' = r.id;
    IF pos IS NULL THEN RAISE EXCEPTION 'Nothing was changed: the drawing of % has no area %.', r.floor, r.id; END IF;
    CONTINUE WHEN found_points = r.goes;
    IF found_points IS DISTINCT FROM r.was THEN RAISE EXCEPTION 'Nothing was changed: somebody edited %. Its corners are now %', r.id, found_points; END IF;
    UPDATE floor_plans SET layout = jsonb_set(layout, ARRAY['areas', pos::text, 'points'], r.goes) WHERE name = r.floor AND active;
    moved := moved + 1;
  END LOOP;
  IF moved = 0 THEN RAISE NOTICE 'Nothing to do: both floors are drawn that way already.'; ELSE RAISE NOTICE 'Done: % of 6 areas corrected.', moved; END IF;
END $do$;

-- What it should show (area, corners, east): l4-fitness 25 2328, l4-stairs-3 4 2546, l4-track-3 52 2394, l4-void-2 4 2310, l4-void-3 4 2464, l5-restroom 4 1997
SELECT f.name AS floor, a.area->>'id' AS area, a.area->>'name' AS name, jsonb_array_length(a.area->'points') AS corners,
  (SELECT max((p->>'x')::numeric)::int FROM jsonb_array_elements(a.area->'points') p) AS east
FROM floor_plans f, jsonb_array_elements(f.layout->'areas') a (area)
WHERE f.active AND a.area->>'id' IN ('l4-track-3', 'l4-fitness', 'l4-void-2', 'l4-void-3', 'l4-stairs-3', 'l5-restroom') ORDER BY 1, 2;
-- Rollback: put floor_plans.layout of Levels 4 and 5 back from a backup, or redraw the 6 areas in the admin's Rooms & places.
