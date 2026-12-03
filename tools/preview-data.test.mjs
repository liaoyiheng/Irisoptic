import test from 'node:test';
import assert from 'node:assert/strict';
import path from 'node:path';
import fs from 'node:fs';
import {
  FAVICON_SVG,
  STATIC_FILES,
  WORKSPACE_MODULES,
  filterWorkspaceModules,
  resolveStaticRoute,
} from './preview-data.mjs';

const WORKSPACE_ROOT = path.resolve(import.meta.dirname, '..');

test('resolveStaticRoute resolves root and allowlisted static assets', () => {
  const rootHit = resolveStaticRoute('/', WORKSPACE_ROOT);
  assert.ok(rootHit);
  assert.equal(rootHit.contentType, 'text/html; charset=utf-8');
  assert.equal(rootHit.isImmutable, false);

  const iconHit = resolveStaticRoute('/assets/icon-dark.png', WORKSPACE_ROOT);
  assert.ok(iconHit);
  assert.equal(iconHit.contentType, 'image/png');
  assert.equal(iconHit.isImmutable, true);
  assert.equal(fs.existsSync(iconHit.fullPath), true);
});

test('every allowlisted asset path exists on disk', () => {
  for (const [route, entry] of Object.entries(STATIC_FILES)) {
    const resolved = resolveStaticRoute(route, WORKSPACE_ROOT);
    assert.ok(resolved, `Route ${route} should resolve`);
    assert.equal(
      fs.existsSync(resolved.fullPath),
      true,
      `Asset for ${route} (${entry.rel}) must exist on disk`
    );
  }
});

test('resolveStaticRoute blocks path traversal and unknown paths', () => {
  assert.equal(resolveStaticRoute('/../Cargo.toml', WORKSPACE_ROOT), null);
  assert.equal(resolveStaticRoute('/%2e%2e/package.json', WORKSPACE_ROOT), null);
  assert.equal(resolveStaticRoute('/assets/../../Cargo.toml', WORKSPACE_ROOT), null);
  assert.equal(resolveStaticRoute('/unknown-page', WORKSPACE_ROOT), null);
  assert.equal(resolveStaticRoute('relative/path', WORKSPACE_ROOT), null);
});

test('filterWorkspaceModules filters by category and returns all by default', () => {
  assert.equal(filterWorkspaceModules(WORKSPACE_MODULES, 'all').length, WORKSPACE_MODULES.length);
  const crates = filterWorkspaceModules(WORKSPACE_MODULES, 'crates');
  assert.ok(crates.length >= 5);
  assert.ok(crates.every((item) => item.category === 'crates'));

  const clients = filterWorkspaceModules(WORKSPACE_MODULES, 'clients');
  assert.ok(clients.length >= 2);
  assert.ok(clients.every((item) => item.category === 'clients'));

  const docs = filterWorkspaceModules(WORKSPACE_MODULES, 'docs');
  assert.ok(docs.length >= 2);
  assert.ok(docs.every((item) => item.category === 'docs'));
});

test('FAVICON_SVG contains valid inline SVG markup', () => {
  assert.ok(FAVICON_SVG.startsWith('<svg '));
  assert.ok(FAVICON_SVG.includes('</svg>'));
});
