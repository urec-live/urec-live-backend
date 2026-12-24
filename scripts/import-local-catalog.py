#!/usr/bin/env python3
"""Import an authored catalog into the fixed Docker development DB only."""
import json
from pathlib import Path
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
source = Path(sys.argv[1]) if len(sys.argv) == 2 else None
if source is None:
    sys.exit('Usage: python3 scripts/import-local-catalog.py /path/to/urec-exercise-catalog.json')
catalog = json.loads(source.read_text())
exercises = catalog['exercises']
assert exercises and len({e['id'] for e in exercises}) == len(exercises)
for exercise in exercises:
    exercise['muscleDefinitions'] = catalog['muscleDefinitions']
    exercise['anatomyReferences'] = catalog['anatomyReferences']
payload = json.dumps(exercises).replace("'", "''")
sql = """BEGIN;
ALTER TABLE gym_exercise_catalog ADD COLUMN IF NOT EXISTS aliases text[] NOT NULL DEFAULT '{}';
DO $$
DECLARE item jsonb; gid bigint; eid bigint; matches bigint[];
BEGIN
SELECT id INTO STRICT gid FROM gyms WHERE name = 'UREC' AND active;
FOR item IN SELECT value FROM jsonb_array_elements('PAYLOAD'::jsonb) LOOP
  eid := NULL;
  SELECT exercise_id INTO eid FROM gym_exercise_catalog WHERE gym_id=gid AND exercise_key=item->>'id';
  IF eid IS NULL THEN
    SELECT array_agg(id) INTO matches FROM exercise WHERE owner_id IS NULL AND NOT archived AND lower(name)=lower(item->>'name');
    IF cardinality(matches)>1 THEN RAISE EXCEPTION 'Ambiguous exercise %',item->>'name'; END IF;
    eid := matches[1];
  END IF;
  IF eid IS NULL THEN
    SELECT array_agg(id) INTO matches FROM exercise WHERE owner_id IS NULL AND NOT archived AND lower(name) IN (SELECT lower(value) FROM jsonb_array_elements_text(item->'aliases'));
    IF cardinality(matches)=1 THEN eid := matches[1]; END IF;
  END IF;
  IF eid IS NULL THEN
    INSERT INTO exercise(name,muscle_group,equipment_type,training_type,logging_mode,archived)
    VALUES(item->>'name',item->'muscleGroups'->>0,'OTHER',item->>'trainingType',item->>'loggingMode',false) RETURNING id INTO eid;
  END IF;
  IF EXISTS(SELECT 1 FROM gym_exercise_catalog WHERE gym_id=gid AND exercise_id=eid AND exercise_key<>item->>'id') THEN
    RAISE EXCEPTION 'Catalog keys collide for %',item->>'name';
  END IF;
  INSERT INTO gym_exercise_catalog(gym_id,exercise_id,exercise_key,display_name,aliases,details)
  VALUES(gid,eid,item->>'id',item->>'name',ARRAY(SELECT jsonb_array_elements_text(item->'aliases')),item)
  ON CONFLICT(gym_id,exercise_key) DO UPDATE SET exercise_id=excluded.exercise_id,display_name=excluded.display_name,aliases=excluded.aliases,details=excluded.details;
END LOOP;
END $$;
COMMIT;
SELECT count(*) AS imported_catalog_records FROM gym_exercise_catalog WHERE gym_id=(SELECT id FROM gyms WHERE name='UREC');
""".replace('PAYLOAD', payload)
subprocess.run(['docker','compose','--env-file','.env.dev','-f','compose.dev.yaml','exec','-T','db','psql','-X','-v','ON_ERROR_STOP=1','-U','urec','-d','urec'], input=sql, text=True, cwd=root, check=True)
