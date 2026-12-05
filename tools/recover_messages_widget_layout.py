#!/usr/bin/env python3
"""Recover typed Messages widget layout evidence without guessing native enum meanings."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import re
import struct
import zipfile

from decode_navbar import geometry
from inspect_weather_playback import scene_timing
from mode10 import integer,name_hash,parse,properties,text,walk

PACKAGE='system/app/com.htc.htcmsgwidgets3d.apk'
TEXT_STRINGS=('FontID','String')
TEXT_FLOATS=('LineHeight',)
TEXT_INTS=('HorzAlignment','VertAlignment','LabelHeightMode','LineHeightMode','MaxLineCount','Ellipsis','FadingDirection')
TEXT_BOOLS=('Multiline',)
TRANSFORMS=('Position','Rotation','Scale','PivotPosition','PivotRotation','PivotScale','Opacity')


def digest(data):return hashlib.sha256(data).hexdigest()


def recover(rom):
    with zipfile.ZipFile(rom) as source:
        prop_bytes=source.read('system/build.prop')
        build_properties=dict(line.split('=',1) for line in prop_bytes.decode().splitlines() if '=' in line and not line.startswith('#'))
        density=int(build_properties['ro.sf.lcd_density']);factor=density/160
        native=source.read('system/lib/libmode10.so')
        strings={value.decode('ascii') for value in re.findall(rb'[\x20-\x7e]{3,160}',native)}
        evidence={name:hex(name_hash(name)) for name in (*TEXT_STRINGS,*TEXT_FLOATS,*TEXT_INTS,*TEXT_BOOLS) if name in strings}
        if 'FontID' not in evidence or 'HorzAlignment' not in evidence:raise ValueError('Native text property names not recovered')
        fonts=[{'source':name,'sha256':digest(source.read(name))} for name in ('system/fonts/DroidSans.ttf','system/fonts/DroidSans-Bold.ttf') if name in source.namelist()]
        with zipfile.ZipFile(io.BytesIO(source.read(PACKAGE))) as apk:
            style_xml=apk.read('res/xml/htcmsgwidgets.xml')
            scenes=[]
            for entry in sorted(n for n in apk.namelist() if n.startswith('assets/Port/Messages_') and n.endswith('.m10')):
                data=apk.read(entry);root=parse(data)
                raw={node.offset:properties(node) for node in walk(root) if node.kind==1 and node.tag==name_hash('Node')}
                nodes=[]
                for geometry_node in geometry(root):
                    p=raw[geometry_node['offset']];text_node=name_hash('FontID') in p
                    node={'offset':geometry_node['offset'],'parentOffset':geometry_node['parent_offset'],
                          'name':geometry_node['name'],'typeHash':geometry_node['type_hash']}
                    node['transforms']={name:geometry_node['properties'][name] for name in TRANSFORMS if name in geometry_node['properties']}
                    for name in ('Layer','LayerParent'):
                        if name_hash(name) in p:node[name]=integer(p[name_hash(name)])
                    for name in ('InFrame','Duration','TimelineInFrame'):
                        record=p.get(name_hash(name))
                        if record is not None and record.kind==2 and len(record.payload)==4:node[name]=struct.unpack('<f',record.payload)[0]
                    for name in ('Visible','Pivot'):
                        if name_hash(name) in p:node[name]=bool(bytes(p[name_hash(name)].payload)!=b'\0')
                    if name_hash('Size') in p:
                        size=p[name_hash('Size')]
                        if size.kind==2 and len(size.payload)==8:
                            node['size']=list(struct.unpack('<2f' if text_node else '<2I',size.payload))
                            node['sizeEncoding']='float32' if text_node else 'uint32'
                    if name_hash('DiffuseMap') in p:node['textureId']=integer(p[name_hash('DiffuseMap')])
                    if text_node:
                        label={}
                        for name in TEXT_STRINGS:
                            if name_hash(name) in p:label[name]=text(p[name_hash(name)])
                        for name in TEXT_FLOATS:
                            if name_hash(name) in p:label[name]=struct.unpack('<f',p[name_hash(name)].payload)[0]
                        for name in TEXT_INTS:
                            if name_hash(name) in p:label[name]=integer(p[name_hash(name)])
                        for name in TEXT_BOOLS:
                            if name_hash(name) in p:label[name]=bool(bytes(p[name_hash(name)].payload)!=b'\0')
                        if name_hash('Color') in p:label['colorRgba']=list(struct.unpack('<4f',p[name_hash('Color')].payload))
                        match=re.search(r'(\d+)A$',label.get('FontID',''))
                        if match:
                            label['descriptorSizePx']=int(match[1]);label['descriptorSizeAtStockDensity']=int(match[1])/factor
                        node['text']=label
                    nodes.append(node)
                offsets={node['offset'] for node in nodes}
                if any(node['parentOffset'] is not None and node['parentOffset'] not in offsets for node in nodes):raise ValueError('Missing scene parent')
                scenes.append({'source':PACKAGE+'!/'+entry,'sha256':digest(data),'nodes':nodes,'timelines':scene_timing(data)})
    return {'format':1,'sourcePackage':PACKAGE,
            'density':{'dpi':density,'factor':factor,'source':'system/build.prop','sha256':digest(prop_bytes)},
            'styleDeclaration':{'source':PACKAGE+'!/res/xml/htcmsgwidgets.xml','sha256':digest(style_xml)},
            'propertyNames':{'source':'system/lib/libmode10.so','sha256':digest(native),'names':evidence},
            'fonts':fonts,'scenes':scenes,
            'limits':[
                'Positions and pivots are local to the stored hierarchy; LayerParent can add another transform parent.',
                'Animated values retain sampled frames and interpolation codes, not one arbitrarily selected pose.',
                'Font descriptor sizes are nominal source values; dividing by density is a native-layout starting point, not a glyph-metric equivalence guarantee.',
                'Enum values are preserved numerically; native property names are verified, enum semantics are not inferred.',
                'The controller may change text, colors, fonts, visibility, and list-item height at runtime.']}


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--rom',type=Path,default=Path('res/3.33.401.153.zip'))
    parser.add_argument('--output',type=Path,default=Path('references/3.33.401.153/messages-widget-layout/layout.json'))
    args=parser.parse_args();report=recover(args.rom)
    args.output.parent.mkdir(parents=True,exist_ok=True);args.output.write_text(json.dumps(report,indent=2)+'\n')
    print(f'Recovered {len(report["scenes"])} scenes and {sum("text" in n for scene in report["scenes"] for n in scene["nodes"])} text controls: {args.output}')
