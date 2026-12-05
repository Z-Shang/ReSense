"""Check stock SMS artwork provenance, icon and compiled bubble stretch metadata."""
import hashlib,io,json,tempfile,unittest,zipfile
from pathlib import Path
from prepare_messages_app import prepare
from recover_messages_widget_layout import recover

@unittest.skipUnless(Path('res/3.33.401.153.zip').exists(),'Local HTC ROM required')
class MessagesAssetsTest(unittest.TestCase):
    def test_assets_preserve_original_bytes(self):
        with tempfile.TemporaryDirectory() as directory:
            output=Path(directory);report=prepare('res/3.33.401.153.zip',output)
            with zipfile.ZipFile('res/3.33.401.153.zip') as rom,zipfile.ZipFile(io.BytesIO(rom.read('system/app/Mms.apk'))) as apk:
                self.assertEqual(len(report),124)
                for item in report:
                    data=(output/'drawable-hdpi'/item['resource']).read_bytes();self.assertEqual(data,apk.read(item['source'].split('!/',1)[1]));self.assertEqual(hashlib.sha256(data).hexdigest(),item['sha256'])
                for name in ['message_conversation_me','message_conversation_others']:
                    self.assertIn(b'npTc',(output/'drawable-hdpi'/('msg_'+name+'.png')).read_bytes())
                self.assertEqual((output/'drawable-hdpi/msg_messages.png').read_bytes(),apk.read('res/drawable-hdpi/messages.png'))
            widget_metadata=(output/'raw/msg_widget_provenance.json').read_bytes()
            widgets=json.loads(widget_metadata)
            self.assertEqual([s['name'] for s in widgets['styles']],['card','list','summary'])
            self.assertTrue(all(s['span']==[4,4] for s in widgets['styles']))
            self.assertEqual(len(widgets['scenes']),6)
            with zipfile.ZipFile('res/3.33.401.153.zip') as rom,zipfile.ZipFile(io.BytesIO(rom.read('system/app/com.htc.htcmsgwidgets3d.apk'))) as apk:
                for scene in widgets['scenes']:
                    data=(output/'raw'/scene['resource']).read_bytes()
                    self.assertEqual(data,apk.read(scene['source'].split('!/',1)[1]))
                    self.assertEqual(hashlib.sha256(data).hexdigest(),scene['sha256'])
                for style in ('card','list','summary'):
                    self.assertEqual((output/f'drawable-nodpi/msg_widget_preview_{style}.png').read_bytes(),apk.read(f'res/drawable-normal-hdpi/preview_messages_{style}.png'))
            layout_metadata=(output/'raw/msg_widget_layout.json').read_bytes()
            original=(output/'raw/messages_provenance.json').read_bytes();prepare('res/3.33.401.153.zip',output);self.assertEqual(original,(output/'raw/messages_provenance.json').read_bytes());self.assertEqual(widget_metadata,(output/'raw/msg_widget_provenance.json').read_bytes());self.assertEqual(layout_metadata,(output/'raw/msg_widget_layout.json').read_bytes())
    def test_widget_layout_recovers_typed_geometry_and_native_text_properties(self):
        report=recover('res/3.33.401.153.zip')
        self.assertEqual(report,json.loads(Path('assets/htc/messages/res/raw/msg_widget_layout.json').read_text()))
        self.assertEqual(report['density']['dpi'],240)
        self.assertEqual(report['density']['factor'],1.5)
        self.assertEqual(report['propertyNames']['names']['FontID'],'0x333f0989')
        self.assertEqual(report['propertyNames']['names']['HorzAlignment'],'0x13d62c47')
        scenes={scene['source'].split('/')[-1]:scene for scene in report['scenes']}
        self.assertEqual(len(scenes),6)
        self.assertEqual(sum('text' in node for scene in scenes.values() for node in scene['nodes']),33)
        def node(scene,name):return next(n for n in scenes[scene]['nodes'] if n['name']==name)
        body=node('Messages_Card_ListItem.m10','textlabel.secondary')
        self.assertEqual(body['size'],[438.0,264.0]);self.assertEqual(body['sizeEncoding'],'float32')
        self.assertEqual(body['text']['FontID'],'Droid Sans22A');self.assertEqual(body['text']['MaxLineCount'],13)
        self.assertEqual(node('Messages_Card_ListItem.m10','message_card.png')['size'],[494,491])
        self.assertEqual(node('Messages_Card_ListItem.m10','message_card.png')['sizeEncoding'],'uint32')
        card=node('Messages_Card_ListItem.m10','button.listitem')
        positions=card['transforms']['Position']['samples']
        self.assertTrue(positions)
        self.assertEqual({sample['value'][0] for sample in positions},{269.0})
        self.assertEqual(card['transforms']['PivotPosition']['value'],[-247.0,-246.0,0.0])
        scales={sample['frame']:sample['value'][0] for sample in card['transforms']['Scale']['samples']}
        for frame,scale in [(120,1.0),(160,.9),(200,.79),(240,.65)]:self.assertAlmostEqual(scales[frame],scale,places=5)
        self.assertFalse(any(n.get('textureId')==542553615 for n in scenes['Messages_Card_ListView.m10']['nodes']))
        for scene in ['Messages_List_4x4_ListView.m10','Messages_Summary_4x4_ListView.m10']:
            self.assertTrue(any(n.get('textureId')==542553615 for n in scenes[scene]['nodes']))

        self.assertEqual(next(sample['value'] for sample in positions if sample['frame']==120),[269.0,363.0,0.0])
        self.assertEqual(node('Messages_Summary_4x4_ListItem.m10','textlabel.maintext')['text']['MaxLineCount'],3)
        name=node('Messages_List_4x4_ListItem.m10','textlabel.message_primary')
        self.assertEqual(name['text']['FontID'],'Droid Sans26A')
        self.assertAlmostEqual(name['text']['descriptorSizeAtStockDensity'],26/1.5)
        self.assertEqual(node('Messages_List_4x4_ListItem.m10','textlabel.message_time')['text']['HorzAlignment'],2)
        self.assertTrue(body['transforms']['Position']['animated'])
        markers=[m['name'] for t in scenes['Messages_Card_ListItem.m10']['timelines'] for m in t['markers']]
        self.assertIn('onscreen_first',markers);self.assertIn('item_position5',markers)
        for scene in scenes.values():
            offsets={n['offset'] for n in scene['nodes']}
            self.assertTrue(all(n['parentOffset'] is None or n['parentOffset'] in offsets for n in scene['nodes']))

if __name__=='__main__':unittest.main()
