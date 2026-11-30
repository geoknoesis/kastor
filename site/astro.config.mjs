import { defineConfig } from 'astro/config';
import starlight from '@astrojs/starlight';

const siteUrl = process.env.ASTRO_SITE || 'https://geoknoesis.github.io';
const basePath = process.env.ASTRO_BASE || '/';
const basePrefix = basePath.replace(/\/$/, '');
const ogImageUrl = `${siteUrl.replace(/\/$/, '')}${basePrefix}/assets/kastor-logo-dark-bg.png`;

export default defineConfig({
  site: siteUrl,
  base: basePath,
  integrations: [
    starlight({
      title: 'Kastor',
      description:
        'Domain-first Kotlin & Java 21 SDK for RDF 1.2, native SHACL 1.2 validation, KSP ontology codegen (Kastor Gen), and ontology-quality tooling.',
      favicon: '/assets/kastor-logo-icon.png',
      logo: {
        src: './public/assets/kastor-logo-icon.png',
        alt: 'Kastor',
      },
      social: [
        { icon: 'github', label: 'GitHub', href: 'https://github.com/geoknoesis/kastor' },
      ],
      head: [
        {
          tag: 'link',
          attrs: { rel: 'preconnect', href: 'https://fonts.googleapis.com' },
        },
        {
          tag: 'link',
          attrs: { rel: 'preconnect', href: 'https://fonts.gstatic.com', crossorigin: '' },
        },
        {
          tag: 'link',
          attrs: {
            rel: 'stylesheet',
            href: 'https://fonts.googleapis.com/css2?family=JetBrains+Mono:wght@400;500;600&family=Plus+Jakarta+Sans:wght@400;500;600;700;800&display=swap',
          },
        },
        {
          tag: 'meta',
          attrs: { property: 'og:image', content: ogImageUrl },
        },
        {
          tag: 'meta',
          attrs: { name: 'twitter:image', content: ogImageUrl },
        },
        {
          tag: 'script',
          attrs: { type: 'module' },
          content: `
            const blocks = document.querySelectorAll('pre[data-language="mermaid"]');
            if (blocks.length > 0) {
              const { default: mermaid } = await import('https://cdn.jsdelivr.net/npm/mermaid@11/dist/mermaid.esm.min.mjs');
              const theme = document.documentElement.dataset.theme === 'light' ? 'default' : 'dark';
              mermaid.initialize({ startOnLoad: false, theme, securityLevel: 'strict' });
              const nodes = [];
              for (const pre of blocks) {
                const lines = pre.querySelectorAll('.ec-line .code');
                const source = lines.length > 0
                  ? Array.from(lines, (el) => el.textContent ?? '').join('\\n')
                  : (pre.textContent ?? '');
                const container = document.createElement('div');
                container.className = 'mermaid';
                container.textContent = source;
                const target = pre.closest('.expressive-code') || pre;
                target.replaceWith(container);
                nodes.push(container);
              }
              await mermaid.run({ nodes });
            }
          `,
        },
      ],
      customCss: ['./src/styles/kastor.css'],
      expressiveCode: {
        themes: ['github-dark', 'github-light'],
        styleOverrides: {
          borderRadius: '0.65rem',
        },
      },
      sidebar: [
        {
          label: 'Start Here',
          items: [
            { label: 'Kastor in 5 Minutes', slug: 'kastor/getting-started/kastor-in-5-minutes' },
            { label: 'Installation & BOM', slug: 'kastor/getting-started/installation' },
            { label: 'Quick Start (Kotlin)', slug: 'kastor/getting-started/quick-start' },
            { label: 'Java 21 Quick Start', slug: 'kastor/getting-started/java-quickstart' },
            { label: 'Spring Boot 3 Quick Start', slug: 'kastor/getting-started/spring-boot-quickstart' },
            { label: 'Compare with Jena & RDF4J', slug: 'kastor/getting-started/comparison-with-other-apis' },
            {
              label: 'More Onboarding',
              collapsed: true,
              items: [
                { label: 'Documentation Hub', slug: 'kastor' },
                { label: 'Getting Started Overview', slug: 'kastor/getting-started' },
                { label: 'How Docs Fit Together', slug: 'kastor/getting-started/documentation-guide' },
                { label: 'Configuration Variants', slug: 'kastor/getting-started/configuration-variants' },
                { label: 'Benefits', slug: 'kastor/getting-started/benefits' },
                { label: 'DSL vs Explicit Triples', slug: 'kastor/getting-started/comparisons' },
              ],
            },
          ],
        },
        {
          label: 'Tutorials',
          collapsed: true,
          items: [
            { label: 'Overview', slug: 'kastor/tutorials' },
            { label: 'Hello World', slug: 'kastor/tutorials/hello-world' },
            { label: 'Load & Query RDF', slug: 'kastor/tutorials/load-and-query' },
            { label: 'Remote SPARQL Endpoint', slug: 'kastor/tutorials/remote-endpoint' },
            { label: 'Apache Jena Bridge', slug: 'kastor/tutorials/jena-bridge' },
            { label: 'DCAT Catalog Workshop', slug: 'kastor/tutorials/dcat-catalog-workshop' },
            { label: 'Examples Overview', slug: 'kastor/examples' },
          ],
        },
        {
          label: 'How-To Guides',
          collapsed: true,
          items: [
            {
              label: 'Graphs, Datasets & I/O',
              collapsed: true,
              items: [
                { label: 'Parse RDF', slug: 'kastor/guides/how-to-parse-rdf' },
                { label: 'Serialize RDF', slug: 'kastor/guides/how-to-serialize-rdf' },
                { label: 'JSON-LD Compaction & Framing', slug: 'kastor/guides/json-ld-compaction-framing' },
                { label: 'Use Datasets', slug: 'kastor/guides/how-to-use-datasets' },
                { label: 'Named Graphs', slug: 'kastor/guides/how-to-named-graphs' },
                { label: 'Transactions', slug: 'kastor/guides/how-to-transactions' },
                { label: 'Supported Formats', slug: 'kastor/advanced/formats' },
              ],
            },
            {
              label: 'SPARQL & Vocabularies',
              collapsed: true,
              items: [
                { label: 'Query DSL Tutorial', slug: 'kastor/guides/kastor-query-dsl-tutorial' },
                { label: 'SPARQL Bindings & Flows', slug: 'kastor/guides/how-to-sparql-bindings-and-flows' },
                { label: 'Create a Vocabulary', slug: 'kastor/guides/how-to-create-vocabulary' },
              ],
            },
            {
              label: 'SHACL, Reasoning & Quality',
              collapsed: true,
              items: [
                { label: 'Create SHACL Shapes', slug: 'kastor/guides/how-to-create-shacl-shapes' },
                { label: 'Validate with SHACL', slug: 'kastor/guides/how-to-validate-shacl' },
                { label: 'Perform Reasoning', slug: 'kastor/guides/how-to-reasoning' },
                { label: 'Check Ontology Quality', slug: 'kastor/guides/how-to-ontology-quality' },
              ],
            },
            {
              label: 'Production & Operations',
              collapsed: true,
              items: [
                { label: 'Testing RDF Graphs', slug: 'kastor/guides/how-to-test-rdf-graphs' },
                { label: 'Error Handling', slug: 'kastor/guides/error-handling' },
                { label: 'Performance Tuning', slug: 'kastor/guides/performance' },
                { label: 'Debug Mode', slug: 'kastor/guides/debug-mode' },
                { label: 'Best Practices', slug: 'kastor/guides/best-practices' },
                { label: 'Troubleshooting', slug: 'kastor/guides/troubleshooting' },
              ],
            },
            {
              label: 'Platform & Recipes',
              collapsed: true,
              items: [
                { label: 'Android & KMP', slug: 'kastor/guides/android-kmp' },
                { label: 'Extending Kastor (SPI)', slug: 'kastor/guides/extending' },
                { label: 'Cookbook', slug: 'kastor/guides/cookbook' },
                { label: 'FAQ', slug: 'kastor/guides/faq' },
                { label: 'All Guides Index', slug: 'kastor/guides' },
              ],
            },
          ],
        },
        {
          label: 'Features & Backends',
          collapsed: true,
          items: [
            {
              label: 'Standards & AI',
              collapsed: true,
              items: [
                { label: 'SHACL 1.2 Validation', slug: 'kastor/features/shacl-validation' },
                { label: 'Reasoning (RDFS / OWL / HermiT)', slug: 'kastor/features/reasoning' },
                { label: 'Ontology Quality & AI', slug: 'kastor/features/ontology-quality' },
                { label: 'RDF-star & RDF 1.2', slug: 'kastor/features/rdf-star' },
                { label: 'SPARQL 1.2', slug: 'kastor/features/sparql-12' },
              ],
            },
            {
              label: 'Storage & Query Providers',
              collapsed: true,
              items: [
                { label: 'Providers Overview', slug: 'kastor/providers' },
                { label: 'Memory Provider', slug: 'kastor/providers/memory' },
                { label: 'Apache Jena', slug: 'kastor/providers/jena' },
                { label: 'Eclipse RDF4J', slug: 'kastor/providers/rdf4j' },
                { label: 'Remote SPARQL', slug: 'kastor/providers/sparql' },
                { label: 'Provider Comparison', slug: 'kastor/providers/provider-comparison' },
              ],
            },
            {
              label: 'Provider Capabilities & SPI',
              collapsed: true,
              items: [
                { label: 'Enhanced Providers', slug: 'kastor/features/enhanced-providers' },
                { label: 'Provider Capabilities', slug: 'kastor/features/provider-capabilities' },
                { label: 'Registry Management', slug: 'kastor/features/registry-management' },
                { label: 'Service Description', slug: 'kastor/features/service-description' },
                { label: 'Extension Functions', slug: 'kastor/features/extension-functions' },
              ],
            },
          ],
        },
        {
          label: 'Kastor Gen (KSP)',
          collapsed: true,
          items: [
            { label: 'Overview', slug: 'kastor-gen' },
            {
              label: 'Tutorials',
              collapsed: true,
              items: [
                { label: 'Getting Started', slug: 'kastor-gen/tutorials/getting-started' },
                { label: 'Core Concepts', slug: 'kastor-gen/tutorials/core-concepts' },
                { label: 'Domain Modeling', slug: 'kastor-gen/tutorials/domain-modeling' },
                { label: 'Ontology Generation', slug: 'kastor-gen/tutorials/ontology-generation' },
                { label: 'RDF Integration', slug: 'kastor-gen/tutorials/rdf-integration' },
                { label: 'Validation', slug: 'kastor-gen/tutorials/validation' },
              ],
            },
            {
              label: 'Guides & Architecture',
              collapsed: true,
              items: [
                { label: 'Gradle Configuration', slug: 'kastor-gen/tutorials/gradle-configuration' },
                { label: 'Prefix Mappings', slug: 'kastor-gen/tutorials/prefix-mappings' },
                { label: 'Incremental Builds', slug: 'kastor-gen/guides/incremental-builds' },
                { label: 'Serializing Domain Instances', slug: 'kastor-gen/guides/serializing-domain-instances' },
                { label: 'Advanced Usage', slug: 'kastor-gen/tutorials/advanced-usage' },
                { label: 'Lean Architecture', slug: 'kastor-gen/design/lean-architecture' },
              ],
            },
            {
              label: 'Reference & FAQ',
              collapsed: true,
              items: [
                { label: 'Annotations', slug: 'kastor-gen/reference/annotations' },
                { label: 'Gradle Plugin', slug: 'kastor-gen/reference/gradle-plugin' },
                { label: 'KSP Processor', slug: 'kastor-gen/reference/processor' },
                { label: 'Runtime', slug: 'kastor-gen/reference/runtime' },
                { label: 'Validation Reference', slug: 'kastor-gen/reference/validation' },
                { label: 'Best Practices', slug: 'kastor-gen/best-practices' },
                { label: 'FAQ', slug: 'kastor-gen/faq' },
              ],
            },
          ],
        },
        {
          label: 'API & Reference',
          collapsed: true,
          items: [
            { label: 'KDoc API Reference (Dokka) ↗', link: '/api/' },
            {
              label: 'Core API & Types',
              collapsed: true,
              items: [
                { label: 'API Reference', slug: 'kastor/api/api-reference' },
                { label: 'Core API', slug: 'kastor/api/core-api' },
                { label: 'DSL Reference', slug: 'kastor/reference/dsl' },
                { label: 'Repository & Factory', slug: 'kastor/reference/repository' },
                { label: 'Dataset Reference', slug: 'kastor/reference/dataset' },
                { label: 'Types Reference', slug: 'kastor/reference/types' },
                { label: 'Transactions API', slug: 'kastor/api/transactions' },
                { label: 'Repository Manager', slug: 'kastor/api/repository-manager' },
              ],
            },
            {
              label: 'Vocabulary DSL Guides',
              collapsed: true,
              items: [
                { label: 'Compact DSL', slug: 'kastor/api/compact-dsl-guide' },
                { label: 'SHACL DSL', slug: 'kastor/api/shacl-dsl-guide' },
                { label: 'OWL DSL', slug: 'kastor/api/owl-dsl-guide' },
                { label: 'RDFS DSL', slug: 'kastor/api/rdfs-dsl-guide' },
                { label: 'SKOS DSL', slug: 'kastor/api/skos-dsl-guide' },
                { label: 'PROV-O DSL', slug: 'kastor/api/prov-o-dsl-guide' },
                { label: 'BFO & Metadata DSLs', slug: 'kastor/api/metadata-vocabulary-dsls' },
              ],
            },
            {
              label: 'Quickrefs & Contracts',
              collapsed: true,
              items: [
                { label: 'SHACL DSL Quickref', slug: 'kastor/resources/shacl-dsl-quickref' },
                { label: 'Vocabularies Quickref', slug: 'kastor/resources/vocabularies-quickref' },
                { label: 'Vocabularies Index', slug: 'kastor/resources/vocabularies-index' },
                { label: 'RDF Terms', slug: 'kastor/resources/rdfterms' },
                { label: 'Error Codes', slug: 'kastor/reference/error-codes' },
                { label: 'Compatibility & Versioning', slug: 'kastor/reference/versioning-policy' },
                { label: 'Release Contract', slug: 'reference/release-contract' },
              ],
            },
          ],
        },
        {
          label: 'Concepts, Migration & Project',
          collapsed: true,
          items: [
            {
              label: 'Migration Guides',
              collapsed: true,
              items: [
                { label: 'Migrating to 0.3', slug: 'kastor/guides/migrating-to-03' },
                { label: 'Migrating to 0.2 (RDF 1.2)', slug: 'kastor/guides/migrating-to-rdf-12' },
              ],
            },
            {
              label: 'Architecture & Concepts',
              collapsed: true,
              items: [
                { label: 'Repository Architecture', slug: 'kastor/concepts/architecture' },
                { label: 'Design Philosophy', slug: 'kastor/philosophy' },
                { label: 'RDF Fundamentals', slug: 'kastor/concepts/rdf-fundamentals' },
                { label: 'RDF 1.2 & Conformance', slug: 'kastor/concepts/rdf-12-conformance' },
                { label: 'SPARQL Fundamentals', slug: 'kastor/concepts/sparql-fundamentals' },
                { label: 'Datasets & Vocabularies', slug: 'kastor/concepts/datasets' },
                { label: 'Glossary', slug: 'kastor/concepts/glossary' },
              ],
            },
            {
              label: 'Project & Specs',
              collapsed: true,
              items: [
                { label: 'Implementation Status', slug: 'kastor/project/status' },
                { label: 'Roadmap', slug: 'kastor/project/roadmap' },
                { label: 'Code Quality', slug: 'kastor/project/code-quality' },
                { label: 'Performance Benchmarks', slug: 'kastor/performance' },
                { label: 'PRISM Specification', slug: 'prism/specification' },
              ],
            },
          ],
        },
      ],
    }),
  ],
});
