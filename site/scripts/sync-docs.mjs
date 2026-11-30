import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const siteDir = path.resolve(__dirname, '..');
const repoRoot = path.resolve(siteDir, '..');
const sourceDocsDir = path.join(repoRoot, 'docs');
const targetDocsDir = path.join(siteDir, 'src', 'content', 'docs');
const publicDir = path.join(siteDir, 'public');
const homeTemplate = path.join(siteDir, 'src', 'pages-templates', 'index.mdx');

const astroCacheDir = path.join(siteDir, 'node_modules', '.astro');

const SKIP_DIRS = new Set(['_data', '_includes', '_layouts', '_site', 'assets', 'node_modules']);
const SKIP_FILES = new Set(['Gemfile', 'Gemfile.lock', 'SUMMARY.md', '_config.yml', 'index.html', 'README.md']);
const EXCLUDED_DIRS_REL = new Set(['kastor/design']);
const EXCLUDED_FILES_REL = new Set([
  'reference/dependency-upgrade-plan.md',
  'reference/documentation-quality.md',
  'reference/release-checklist.md',
]);

function isExcludedRelPath(relPosix) {
  const norm = relPosix.replace(/^\/+/, '').replace(/\/+$/, '');
  if (EXCLUDED_FILES_REL.has(norm)) return true;
  for (const dir of EXCLUDED_DIRS_REL) {
    if (norm === dir || norm.startsWith(`${dir}/`)) return true;
  }
  return false;
}

function cleanDir(dir) {
  if (fs.existsSync(dir)) {
    fs.rmSync(dir, { recursive: true, force: true });
  }
  fs.mkdirSync(dir, { recursive: true });
}

function copyAssets() {
  const srcAssets = path.join(sourceDocsDir, 'assets');
  const dstAssets = path.join(publicDir, 'assets');
  cleanDir(dstAssets);
  for (const entry of fs.readdirSync(srcAssets, { withFileTypes: true })) {
    if (entry.name === 'css' || entry.name === 'LOGO.md') continue;
    const from = path.join(srcAssets, entry.name);
    const to = path.join(dstAssets, entry.name);
    fs.cpSync(from, to, { recursive: true });
  }
  const srcPrism = path.join(sourceDocsDir, 'prism');
  if (fs.existsSync(srcPrism)) {
    const dstPrism = path.join(publicDir, 'prism');
    cleanDir(dstPrism);
    for (const sub of ['spec', 'vocab']) {
      const from = path.join(srcPrism, sub);
      if (fs.existsSync(from)) {
        fs.cpSync(from, path.join(dstPrism, sub), { recursive: true });
      }
    }
  }
  const srcPerf = path.join(sourceDocsDir, 'kastor', 'performance');
  if (fs.existsSync(srcPerf)) {
    const dstPerf = path.join(publicDir, 'kastor', 'performance');
    cleanDir(dstPerf);
    for (const entry of fs.readdirSync(srcPerf, { withFileTypes: true })) {
      if (!entry.isFile()) continue;
      if (/\.(?:json|csv)$/i.test(entry.name)) {
        fs.copyFileSync(path.join(srcPerf, entry.name), path.join(dstPerf, entry.name));
      }
    }
  }
}

function extractFrontmatter(raw) {
  const match = raw.match(/^---\r?\n([\s\S]*?)\r?\n---\r?\n?/);
  if (!match) return { frontmatter: null, body: raw };
  return { frontmatter: match[1], body: raw.slice(match[0].length) };
}

function titleFromPath(relPath) {
  const base = path.basename(relPath, path.extname(relPath));
  const raw = base.toLowerCase() === 'readme' ? path.basename(path.dirname(relPath)) : base;
  return raw
    .replace(/[-_]+/g, ' ')
    .replace(/\b\w/g, (c) => c.toUpperCase());
}

function extractTitle(body, relPath) {
  const h1 = body.match(/^#\s+(.+)$/m);
  if (h1) {
    return h1[1].replace(/`([^`]+)`/g, '$1').replace(/\[([^\]]+)\]\([^)]+\)/g, '$1').trim();
  }
  return titleFromPath(relPath);
}

function stripLeadingH1(body) {
  return body.replace(/^\s*#\s+.+\r?\n+/, '');
}

function rewriteMarkdownLinks(body, relPosixDir) {
  // Rewrite links outside fenced code blocks
  const lines = body.split(/\r?\n/);
  let inFence = false;
  const basePrefix = (process.env.ASTRO_BASE || '/').replace(/\/$/, '');

  return lines
    .map((line) => {
      if (line.trim().startsWith('```')) {
        inFence = !inFence;
        return line;
      }
      if (inFence) return line;

      // Strip Jekyll include directives
      if (/^\s*\{%\s*include\s+[^%]+\s*%\}\s*$/.test(line)) {
        return '';
      }

      return line.replace(/(!?\[[^\]]*\]\()([^)\s]+)(\s+"[^"]*")?\)/g, (full, prefix, href, titlePart = '') => {
        if (prefix.startsWith('!')) return full;
        if (/^(https?:|mailto:|#)/i.test(href)) return full;

        const [rawPath, hashPart] = href.split('#');
        const hash = hashPart ? `#${hashPart}` : '';

        if (!rawPath) return full;

        // Links pointing outside docs/ (e.g. ../../../README.md or ../../CHANGELOG.md)
        const resolvedFromDocs = rawPath.startsWith('/')
          ? path.posix.normalize(rawPath.slice(1))
          : path.posix.normalize(path.posix.join(relPosixDir, rawPath));
        if (resolvedFromDocs.startsWith('..')) {
          const repoRel = path.posix.normalize(path.posix.join('docs', resolvedFromDocs));
          return `${prefix}https://github.com/geoknoesis/kastor/blob/main/${repoRel}${hash}${titlePart})`;
        }

        // Links pointing to internal docs excluded from the public Starlight site
        if (isExcludedRelPath(resolvedFromDocs)) {
          const repoRel = path.posix.normalize(path.posix.join('docs', resolvedFromDocs));
          return `${prefix}https://github.com/geoknoesis/kastor/blob/main/${repoRel}${hash}${titlePart})`;
        }

        // Convert .md / README.md / index.md / .html links to Starlight clean routes
        if (rawPath.endsWith('.md') || rawPath.endsWith('.html') || rawPath.endsWith('/')) {
          let route = resolvedFromDocs;
          route = route.replace(/(^|\/)(?:README|index)\.md$/i, '$1');
          route = route.replace(/\.md$/i, '');
          route = route.replace(/(^|\/)index\.html$/i, '$1');
          route = route.replace(/\.html$/i, '');
          route = route
            .split('/')
            .filter(Boolean)
            .map((seg) => seg.toLowerCase().replace(/\./g, ''))
            .join('/');
          const finalUrl = route ? `${basePrefix}/${route}/${hash}` : `${basePrefix}/${hash}`;
          return `${prefix}${finalUrl}${titlePart})`;
        }

        // Rewrite relative static data/vocab links (.ttl, .json, .csv) to served public paths
        if (/\.(?:ttl|json|csv)$/i.test(rawPath)) {
          return `${prefix}${basePrefix}/${resolvedFromDocs}${hash}${titlePart})`;
        }

        return full;
      });
    })
    .join('\n');
}

function syncMarkdownFiles(dir, relDir = '') {
  let count = 0;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const relPosix = relDir ? path.posix.join(relDir, entry.name) : entry.name;
    if (entry.isDirectory()) {
      if (SKIP_DIRS.has(entry.name) || isExcludedRelPath(relPosix)) continue;
      count += syncMarkdownFiles(path.join(dir, entry.name), relPosix);
      continue;
    }
    if (!entry.name.endsWith('.md')) continue;
    if (!relDir && SKIP_FILES.has(entry.name)) continue;
    if (isExcludedRelPath(relPosix)) continue;

    const srcFile = path.join(dir, entry.name);
    const raw = fs.readFileSync(srcFile, 'utf8');
    const { frontmatter, body: rawBody } = extractFrontmatter(raw);

    let title = extractTitle(rawBody, relPosix);
    let description = '';
    if (frontmatter) {
      const tm = frontmatter.match(/^title:\s*(.+)$/m);
      if (tm) title = tm[1].trim().replace(/^["']|["']$/g, '');
      const dm = frontmatter.match(/^description:\s*(.+)$/m);
      if (dm) description = dm[1].trim().replace(/^["']|["']$/g, '');
    }

    const cleanedBody = rewriteMarkdownLinks(stripLeadingH1(rawBody), relDir);
    const editUrl = `https://github.com/geoknoesis/kastor/edit/main/docs/${relPosix}`;
    const fmLines = ['---', `title: ${JSON.stringify(title)}`];
    if (description) fmLines.push(`description: ${JSON.stringify(description)}`);
    fmLines.push(`editUrl: ${JSON.stringify(editUrl)}`);
    fmLines.push('---', '');

    const outName = entry.name.toLowerCase() === 'readme.md' ? 'index.md' : entry.name;
    const dstDir = path.join(targetDocsDir, relDir);
    fs.mkdirSync(dstDir, { recursive: true });
    fs.writeFileSync(path.join(dstDir, outName), fmLines.join('\n') + cleanedBody, 'utf8');
    count += 1;
  }
  return count;
}

if (fs.existsSync(astroCacheDir)) {
  fs.rmSync(astroCacheDir, { recursive: true, force: true });
}
cleanDir(targetDocsDir);
copyAssets();
const syncedCount = syncMarkdownFiles(sourceDocsDir);
fs.copyFileSync(homeTemplate, path.join(targetDocsDir, 'index.mdx'));
console.log(`Synced ${syncedCount} Markdown docs + home page into site/src/content/docs`);
