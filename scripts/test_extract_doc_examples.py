import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('doc_examples', Path(__file__).with_name('extract-doc-examples.py'))
examples = importlib.util.module_from_spec(spec)
spec.loader.exec_module(examples)


class DocumentationExamplesTest(unittest.TestCase):
    def test_marker_is_unique_and_immediately_precedes_code(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            path = root / 'README.md'
            path.write_text('<!-- doc-example: test -->\n```kotlin\nval x = 1\n```', encoding='utf-8')
            self.assertIn('val x = 1', examples.extract(root, {'file': 'README.md', 'marker': 'test'}))
            path.write_text('<!-- doc-example: test -->\nprose\n```kotlin\nval x = 1\n```', encoding='utf-8')
            with self.assertRaises(ValueError):
                examples.extract(root, {'file': 'README.md', 'marker': 'test'})

    def test_block_index_requires_a_reviewed_prefix(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'README.md').write_text('```kotlin\nval x = 1\n```', encoding='utf-8')
            with self.assertRaises(ValueError):
                examples.extract(root, {'file': 'README.md', 'index': 0, 'startsWith': 'val renamed'})

    def test_sources_cannot_escape_module(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(ValueError):
                examples.extract(Path(directory), {'file': '../README.md', 'marker': 'test'})

    def test_generation_separates_imports_and_compile_only_cases(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'README.md').write_text('```kotlin\nimport java.time.Duration\nval x = Duration.ZERO\n```', encoding='utf-8')
            config = {'examples': [{'id': 'network', 'blocks': [{'file': 'README.md', 'index': 0, 'startsWith': 'import'}], 'execute': False}]}
            manifest = root / 'examples.json'
            manifest.write_text(json.dumps(config), encoding='utf-8')
            self.assertEqual(examples.generate(root, manifest, root / 'build/docs'), (1, 0))
            generated = (root / 'build/docs/Doc_network.kt').read_text(encoding='utf-8')
            self.assertLess(generated.index('import java.time'), generated.index('fun example'))
            self.assertNotIn('network.example()', (root / 'build/docs/DocumentationExamples.kt').read_text(encoding='utf-8'))
            with self.assertRaises(ValueError):
                examples.generate(root, manifest, root / 'src')

    def test_removed_fixture_does_not_leave_stale_kotlin(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            manifest = root / 'examples.json'
            manifest.write_text('{"examples": []}', encoding='utf-8')
            output = root / 'build/docs'
            output.mkdir(parents=True)
            (output / 'Doc_removed.kt').write_text('invalid stale source', encoding='utf-8')
            examples.generate(root, manifest, output)
            self.assertFalse((output / 'Doc_removed.kt').exists())


if __name__ == '__main__':
    unittest.main()
