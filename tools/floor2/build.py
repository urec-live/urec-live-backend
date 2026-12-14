"""Run from the workspace root. Source photos stay in the local review package."""
import csv, glob, json, re, zipfile, openpyxl
from pathlib import Path
out=Path(__file__).parent
src=Path.home()/'Downloads/mapreferenceimages/Floor2'
book=openpyxl.load_workbook(glob.glob('*Floor 2*.xlsx')[0],read_only=True,data_only=True)
def rows(name): return list(book[name].values)[5:]
photos={r[1]:r[2] for r in rows('Photo Index')[:59]}
ex={}
for r in rows('Exercises'):
    name,group,secondary,equip,training,mode=r[2:8]
    n=int(r[1][-3:])
    if n==23: group='Chest'
    if n==49: group='Adductors'
    if n==79: group='Shoulders'
    if n in (77,78): group='Quads'
    pattern,helpers={
        'Chest':('Horizontal push','Triceps, Shoulders'),'Shoulders':('Vertical push','Triceps'),
        'Back':('Horizontal pull','Biceps, Rear deltoids'),'Glutes':('Hip extension','Hamstrings'),
        'Core':('Trunk flexion','Hip flexors'),'Quads':('Knee extension','Glutes'),
        'Hamstrings':('Knee flexion','Calves'),'Calves':('Plantar flexion',''),
        'Triceps':('Elbow extension',''),'Biceps':('Elbow flexion','Forearms'),
        'Full Body':('Locomotion','Quads, Hamstrings, Glutes, Calves'),
        'Adductors':('Hip adduction','')
    }[group]
    if n in [6,31,32,33,34,35,61,62,74]:pattern='Vertical pull'
    if n in [4,10,72]:pattern,helpers='Trunk rotation','Obliques'
    if n in [12,47,90,94]:pattern,helpers='Horizontal adduction','Shoulders'
    if n in [16,50]:pattern,helpers='Hip abduction','Hip abductors'
    if n in [57,101]:pattern,helpers='Back extension','Glutes, Hamstrings'
    if n in [48,70,84]:pattern,helpers=('Horizontal abduction' if n==48 else 'Shoulder abduction'),'Upper back'
    if n in [2,56,87,89]:pattern,helpers='Squat or lunge','Glutes, Hamstrings'
    if n==52: helpers=''
    if n in [65,66]:pattern='Hip flexion'
    if n in [77,78]:pattern,helpers='Cycling','Hamstrings, Glutes, Calves'
    if n==79:pattern,helpers='Arm cycling','Biceps, Triceps, Chest, Back'
    if n==88:pattern,helpers='Hip hinge','Glutes, Lower back'
    if n==92:pattern,helpers='Loaded carry','Forearms, Core'
    if n in (63,64):pattern,helpers='Dip','Shoulders, '+('Chest' if n==63 else 'Triceps')
    cue={'Locomotion':'Start at an easy pace and keep a steady stride.','Cycling':'Adjust the seat for a slight knee bend at full reach. Pedal smoothly.','Arm cycling':'Align the handles near shoulder height and turn them smoothly.','Loaded carry':'Stand tall and walk steadily with the weights at your sides.'}.get(pattern,'Use a comfortable range of motion. Keep the movement controlled on the way out and back.')
    ex[r[1]]=dict(name=name,muscleGroup=group,secondaryMuscles=secondary or helpers,equipmentType=equip,trainingType=training,loggingMode=mode,movementPattern=pattern,instructions=cue)
# Distinct rows relative to the window, central stairs, assessment room and mirror wall.
spots={}
def row(ids,x,y,dx,dy=0):
    for j,i in enumerate(ids):spots.setdefault(i,[]).append((x+j*dx,y+j*dy))
row([1,2,3,4],952,550,65);row([8,7,6,5],952,614,65)
row([17,16,15,14,13,12,11,9],1094,292,63)
row([18]*5+[19]*4,1094,157,56)
row([32,31,30,29,28,27],1094,224,62)
row([26,25,24,23,22,21],1094,91,62)
row([38]*2+[37]*2+[36]+[35]*4+[34]*2+[33]*2,1090,36,41)
row([10,20,48],1470,385,56)
row([39,40],1340,600,66);row([42,41],1340,674,66)
row([43,43],1572,520,0,100)
row([44,44,45,45],1506,493,0,60)
row([46,47],1445,515,0,54)
items=[]; types={}
for r in rows('Inventory'):
    k=r[1];i=int(k[-2:])
    clean=lambda x:'' if not x or re.search('verify|candidate|unverified|mark$',x) else x
    title={9:'Matrix Versa Pec Fly / Rear Delt',16:'Matrix Leg Press',26:'Matrix Leg Press',29:'Matrix Ultra Pec Fly / Rear Delt',36:'Krankcycle Arm Ergometer',43:'Dumbbell Rack',44:'Adjustable Bench',45:'Upright Utility Bench'}.get(i,r[17])
    key='F2-16' if i==26 else k
    types[key]=dict(key=key,name=title,manufacturer=clean(r[3]),model=clean(r[4]).split(',')[0],category=r[5],exercises=[ex[l[2]] for l in rows('Exercise Links') if l[1]==k])
    assert len(spots[i])==r[10] and types[key]['exercises']
    for j,(x,y) in enumerate(spots[i]):
        refs=list(dict.fromkeys([r[13]]+re.findall(r'P\d+',r[12])))
        items.append(dict(id=f'{k}-{j+1:02}',typeKey=key,copy=2 if i==26 else j+1,floorX=x,floorY=y,floorSize=34,assetTag=r[15] or '',zone=r[7],photos=refs,notes=r[16],identity='Uncertain' if 'needs review' in r[14] else 'Likely',position='Estimated',confirmed=False))
def extra(i,key,x,y,refs,notes):
    items.append(dict(id=f'F2-B{i:02}',typeKey=key,copy=1+sum(e['typeKey']==key for e in items),floorX=x,floorY=y,floorSize=34,assetTag='',zone='Fitness',photos=refs.split(),notes=notes,identity='Uncertain',position='Estimated',confirmed=False))
for i,(name,brand,cat) in enumerate([('Strength station','Nautilus','Selectorized strength'),('Cable tower','','Cable strength'),('Smart strength station','EGYM','Smart strength')],49):
    key=f'F2-{i}'
    types[key]=dict(key=key,name=(brand+' '+name).strip(),manufacturer=brand,model='',category=cat,exercises=[] if i!=50 else [ex['EX-026']])
extra(1,'F2-49',985,709,'P11 P58','Window-side tower, left. Verify movement and model.')
extra(2,'F2-49',1060,709,'P11 P58','Window-side tower, right. Verify movement and model.')
extra(3,'F2-50',1150,472,'P20 P22 P34','Cable hardware across stair opening. Check for overlap with Genesis row.')
extra(4,'F2-51',1260,636,'P58 P59','Additional console. Check for overlap with the four named stations.')
extra(5,'F2-44',1445,716,'P15','Additional bench by mirror. Verify bench style and count.')
extra(6,'F2-34',1049,54,'P50 P36','Partly obscured elliptical at the end of the bank. Verify model.')
extra(7,'F2-19',1598,157,'P34 P14','Partial treadmill at the near edge. Verify bank count.')
extra(8,'F2-18',1048,91,'P34 P13','Distant raised deck. Check whether this is an incline trainer or stepper.')
d=dict(version=1,floorNumber=2,width=2480,height=900,types=list(types.values()),pins=items,photos=photos)
assert set(photos)=={p for v in items for p in v['photos']}
assert len({(p['floorX'],p['floorY']) for p in items})==len(items)
f=out/'floor2-equipment.json';f.write_text(json.dumps(d,indent=2,ensure_ascii=False))
with zipfile.ZipFile(src/'Photos-1-001.zip') as z, zipfile.ZipFile(out/'floor2-review.zip','w') as bundle:
    bundle.write(f,'inventory.json')
    for name in photos.values():bundle.writestr(name,z.read(name))
with (out/'floor2-review.csv').open('w',newline='') as fp:
    a=csv.writer(fp,lineterminator="\n");a.writerow(['Unit','Name','Copy','Category','Manufacturer','Model','Asset','X','Y','Identity','Position','Photos','Notes'])
    for p in items:
        t=types[p['typeKey']];a.writerow([p['id'],t['name'],p['copy'],t['category'],t['manufacturer'],t['model'],p['assetTag'],p['floorX'],p['floorY'],p['identity'],p['position'],' '.join(p['photos']),p['notes']])
print(len(items),len(types),len(photos))
