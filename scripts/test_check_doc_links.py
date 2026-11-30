import importlib.util
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('doc_links', Path(__file__).with_name('check-doc-links.py'))
docs = importlib.util.module_from_spec(spec)
spec.loader.exec_module(docs)


class DocumentationLinksTest(unittest.TestCase):
    def check_tree(self, files):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name, text in files.items():
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text, encoding='utf-8')
            return docs.check(root)

    def test_missing_target_and_heading_are_reported(self):
        report = self.check_tree({'README.md': '[missing](gone.md)\n[anchor](other.md#absent)', 'other.md': '# Present\n'})
        self.assertEqual(len(report['problems']), 2)

    def test_links_inside_fences_and_inline_code_are_not_targets(self):
        report = self.check_tree({'README.md': '```kotlin\n"[example](missing.md)"\n```\n`[example](also-missing.md)`\n'})
        self.assertEqual(report['problems'], [])

    def test_unclosed_fence_is_rejected_with_its_line(self):
        report = self.check_tree({'README.md': '# Test\n\n```kotlin\nval x = 1\n'})
        self.assertIn(':3: unclosed', report['problems'][0])

    def test_longer_closing_fence_and_tilde_fence(self):
        self.assertIsNone(docs.visible('~~~kotlin\ntext\n~~~~\n')[1])
        self.assertIsNone(docs.visible('```kotlin\ntext\n````\n')[1])

    def test_shorter_closing_fence_does_not_close(self):
        self.assertEqual(docs.visible('````kotlin\n```\n')[1], 1)

    def test_duplicate_and_formatted_heading_ids(self):
        found = docs.anchors('# A `type`\n# A `type`\n# [Linked](page.md)\n')
        self.assertTrue({'a-type', 'a-type-1', 'linked'} <= found)

    def test_setext_explicit_html_and_kramdown_ids(self):
        found = docs.anchors('Title\n=====\n# Heading {#explicit}\n<a id="custom"></a>\n')
        self.assertTrue({'title', 'explicit', 'custom'} <= found)

    def test_rendered_html_links_and_directory_indexes(self):
        report = self.check_tree({'docs/README.md': '[page](guide.html#title)\n[index](guide/)\n',
                                  'docs/guide.md': '# Title\n', 'docs/guide/README.md': '# Index\n'})
        self.assertEqual(report['problems'], [])

    def test_navigation_urls_are_checked(self):
        report = self.check_tree({'docs/index.html': '<h1 id="home">Home</h1>',
                                  'docs/_data/navigation.yml': 'main:\n - url: /missing.html\n'})
        self.assertIn('missing navigation target', report['problems'][0])

    def test_reference_links_and_images(self):
        report = self.check_tree({'README.md': '[guide][a]\n![image](image.svg)\n[a]: page.md\n',
                                  'page.md': '# Page\n', 'image.svg': '<svg/>'})
        self.assertEqual(report['problems'], [])
        self.assertEqual(report['localLinks'], 3)

    def test_undefined_reference_is_rejected(self):
        report = self.check_tree({'README.md': '[guide][missing]\n'})
        self.assertIn('undefined-reference', report['problems'][0])

    def test_parenthesized_and_percent_encoded_paths(self):
        report = self.check_tree({'README.md': '[a](part(one).md)\n[b](my%20page.md)',
                                  'part(one).md': '# A\n', 'my page.md': '# B\n'})
        self.assertEqual(report['problems'], [])

    def test_external_urls_are_not_fetched(self):
        report = self.check_tree({'README.md': '[web](https://example.invalid/missing)\n[email](mailto:help@example.invalid)\n'})
        self.assertEqual(report['problems'], [])
        self.assertEqual(report['localLinks'], 0)

    def test_path_outside_repository_is_rejected(self):
        report = self.check_tree({'README.md': '[outside](../../outside.md)\n'})
        self.assertIn('missing target', report['problems'][0])

    def test_generated_files_are_not_documentation(self):
        report = self.check_tree({'README.md': '# Root', 'build/generated.md': '[bad](missing.md)',
                                  'docs/_site/stale.md': '[bad](missing.md)'})
        self.assertEqual(report['documents'], 1)
        self.assertEqual(report['problems'], [])

    def test_liquid_root_link_uses_site_directory(self):
        report = self.check_tree({'docs/index.html': '<a href="{{ \'/guide.html\' | relative_url }}">Guide</a>',
                                  'docs/guide.md': '# Guide'})
        self.assertEqual(report['problems'], [])

    def test_repository_source_urls_are_still_verified_offline(self):
        report = self.check_tree({'README.md': '[code](https://github.com/geoknoesis/kastor/blob/main/src/missing.kt)'})
        self.assertIn('missing target', report['problems'][0])

    def test_rendered_site_detects_real_heading_ids_and_missing_pages(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'index.html').write_text('<a href="/kastor/page.html#missing">x</a><a href="gone.html">y</a>', encoding='utf-8')
            (root / 'page.html').write_text('<h1 id="present">Title</h1>', encoding='utf-8')
            report = docs.check_rendered(root, '/kastor')
            self.assertEqual(len(report['problems']), 2)

    def test_rendered_site_accepts_project_prefix_and_encoded_anchor(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'index.html').write_text('<a href="/kastor/page.html#my%2Did">x</a>', encoding='utf-8')
            (root / 'page.html').write_text('<h1 id="my-id">Title</h1>', encoding='utf-8')
            self.assertEqual(docs.check_rendered(root, '/kastor')['problems'], [])


if __name__ == '__main__':
    unittest.main()
