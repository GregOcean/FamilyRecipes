import unittest
from normalize_catalog import clean, map_step_images, normalize

class NormalizeTest(unittest.TestCase):
    def test_wiki_link_text_preserved(self):
        self.assertEqual('Boil 125 g flour', clean('Boil 125 [[Cookbook:Gram|g]] [[Cookbook:flour|flour]]', True))
    def test_quantities_and_notes_survive_structured_import(self):
        record=dict(source='UniTools',source_id='test',source_url='https://example.com',author='Author',license='CC BY-SA 4.0',license_url='https://creativecommons.org/licenses/by-sa/4.0/',title='Soup',country='CN',images=[],original=dict(summary={'en':'Soup'},ingredients=[dict(name={'en':'Salt'},quantity=.5,unit='tsp',note={'en':'Do not add more salt than the quantity listed here; especially for children'})],steps=[dict(text={'en':'Do not boil.'})]))
        result,error=normalize(record)
        self.assertIsNone(error)
        self.assertIn('0.5 tsp',result['recipe']['description'])
        self.assertIn('Do not add more',result['recipe']['description'])
        self.assertEqual('Do not boil.',result['steps'][0]['description'])
        self.assertLessEqual(len(result['ingredients'][0]['amount']),50)
        self.assertNotIn('cover_image',result['recipe'])
        self.assertIn('no_verified_cover',result['provenance']['quality_gaps'])
    def test_inline_step_images_are_mapped_to_steps(self):
        procedure='1. 切片\n![a](./1.jpg)\n2. 下锅\n![b](./2.jpg)'
        steps=[dict(step_number=1,description='切片'),dict(step_number=2,description='下锅')]
        media=[dict(local_path='howtocook/raw/test/1.jpg'),dict(local_path='howtocook/raw/test/2.jpg')]
        self.assertEqual(map_step_images('',procedure,steps,media,'HowToCook','howtocook/raw/test/x.md'),{0:'howtocook/raw/test/1.jpg',1:'howtocook/raw/test/2.jpg'})
    def test_trailing_gallery_maps_in_source_order(self):
        procedure='1. 切片\n2. 装盘\n![a](./1.jpg)\n![b](./2.jpg)\n![c](./3.jpg)'
        steps=[dict(step_number=1,description='切片'),dict(step_number=2,description='装盘')]
        media=[dict(local_path='howtocook/raw/test/cover.jpg'),dict(local_path='howtocook/raw/test/1.jpg'),dict(local_path='howtocook/raw/test/2.jpg'),dict(local_path='howtocook/raw/test/3.jpg')]
        self.assertEqual(map_step_images('',procedure,steps,media,'HowToCook','howtocook/raw/test/x.md'),{0:'howtocook/raw/test/1.jpg',1:'howtocook/raw/test/2.jpg'})
if __name__=='__main__':unittest.main()
