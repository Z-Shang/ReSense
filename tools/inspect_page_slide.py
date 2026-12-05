#!/usr/bin/env python3
"""Report bounded Mode10 page and carousel tracks from the user's local ROM.

Does not infer Fusion timeline timing or claim to evaluate the scene hierarchy.
"""
import argparse
import hashlib
import io
import json
import math
from pathlib import Path
import zipfile
from decode_navbar import geometry
from mode10 import parse
from mode10 import properties,walk,name_hash,integer
from inspect_weather_playback import scene_timing


def report(rom):
    scene = 'assets/Port/scenes/Rosie_page_slide_main.m10'
    with zipfile.ZipFile(rom) as archive:
        apk = archive.read('system/app/Rosie.apk')
    with zipfile.ZipFile(io.BytesIO(apk)) as archive:
        data = archive.read(scene)
    root=parse(data)
    nodes=geometry(root)
    raw={node.offset:properties(node) for node in walk(root) if node.kind==1 and node.tag==name_hash('Node')}
    ring=[]
    for node in nodes:
        name=node['name'] or ''
        if name in ('Page_Slide_Z','Page_Slide_X','Center Axis') or name.startswith('Container_Main_'):
            item={'name':name,'offset':node['offset'],'parent_offset':node['parent_offset'],
                  'transforms':{key:value for key,value in node['properties'].items()
                                if key in ('Position','Rotation','Scale','PivotPosition','Opacity')}}
            for key in ('Layer','LayerParent'):
                if name_hash(key) in raw[node['offset']]:item[key]=integer(raw[node['offset']][name_hash(key)])
            position=node['properties'].get('Position',{}).get('value')
            if name.startswith('Container_Main_') and position:
                item['authored_radius_xz']=math.hypot(position[0],position[2])
                item['authored_angle_degrees']=math.degrees(math.atan2(position[0],position[2]))
            selected={}
            for key in ('Position','Rotation','Opacity'):
                values=[]
                for sample in node['properties'].get(key,{}).get('samples',[]):
                    if sample['frame'] in (379,410,420,425,439,440,900,910,915,929,930,1019):
                        value=dict(sample)
                        if key=='Rotation':value['yaw_degrees']=math.degrees(2*math.atan2(sample['value'][1],sample['value'][3]))
                        values.append(value)
                if values:selected[key]=values
            item['selected_samples']=selected
            ring.append(item)
    tracks = []
    for node in nodes:
        if not (node['name'] or '').startswith('Page_template_'):
            continue
        samples = node['properties'].get('Rotation', {}).get('samples', [])
        tracks.append({'name': node['name'], 'offset': node['offset'],
                       'rotation_samples': len(samples),
                       'selected_yaw_degrees': [
                           {'raw_frame': s['frame'],
                            'yaw': round(math.degrees(2 * math.atan2(s['value'][1], s['value'][3])), 4)}
                           for s in samples if s['frame'] in (0, 60, 120, 200)]})
    return {'scene': scene, 'sha256': hashlib.sha256(data).hexdigest(),
            'caveat': 'Stored ring geometry and sampled transforms; runtime camera and scroll controller are not evaluated.',
            'tracks': tracks,'ring_nodes':ring,
            'timelines':scene_timing(data),
            'limits':['Stored parent offsets and LayerParent links are distinct; LayerParent is not a node byte offset.',
                      'Sparse samples and interpolation codes are preserved; absent frames are not evaluated as zero.',
                      'Authoring FPS/markers are sample space; Java drives them from scroll position.',
                      'The effective runtime camera, opacity binding and multi-page sink/rise state are not recovered by this scene report.']}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--rom', type=Path, default=Path('res/3.33.401.153.zip'))
    parser.add_argument('--output', type=Path, default=Path('.toolchain/page-slide-report.json'))
    args = parser.parse_args()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report(args.rom), indent=2) + '\n')
    print(args.output)
