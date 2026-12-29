import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { inspectTrust, readTrust } from './verify-trust.mjs';

const now = new Date('2026-12-29T12:00:00Z');
test('pinned regional public roots pass without approving deployment', () => {
  const report = inspectTrust(readTrust(), now);
  assert.equal(report.checksPassed, true);
  assert.equal(report.certificateCount, 3);
  assert.equal(report.deploymentReady, false);
});

const changes = [
  ['modified bytes', (t) => { t.bundle = Buffer.concat([t.bundle, Buffer.from('\n')]); }],
  ['changed root fingerprint', (t) => { t.manifest.certificates[0].sha256 = '0'.repeat(64); }],
  ['unreviewed source', (t) => { t.manifest.sourceUrl = 'https://untrusted.example.test/bundle.pem'; }],
  ['wrong region', (t) => { t.manifest.region = 'us-west-2'; }],
  ['missing root inventory', (t) => { t.manifest.certificates.pop(); }],
  ['changed expiry metadata', (t) => { t.manifest.certificates[0].validTo = '2121-01-01T00:00:00Z'; }],
  ['private material', (t) => { t.bundle = Buffer.concat([t.bundle, Buffer.from('\n-----BEGIN PRIVATE KEY-----\nfictional-forbidden-marker\n-----END PRIVATE KEY-----\n')]); t.manifest.sha256 = createHash('sha256').update(t.bundle).digest('hex'); }],
  ['duplicate root', (t) => { const root = t.bundle.toString().match(/-----BEGIN CERTIFICATE-----[\s\S]*?-----END CERTIFICATE-----/)[0]; t.bundle = Buffer.from(root + '\n' + root + '\n'); t.manifest.sha256 = createHash('sha256').update(t.bundle).digest('hex'); t.manifest.certificates = [t.manifest.certificates[0], t.manifest.certificates[0]]; }],
];
for (const [name, change] of changes) test(`reject ${name} with bounded diagnostics`, () => {
  const trust = readTrust(); change(trust);
  const report = inspectTrust(trust, now);
  assert.equal(report.checksPassed, false);
  assert.equal(report.deploymentReady, false);
  assert.doesNotMatch(JSON.stringify(report), /BEGIN |fictional-forbidden-marker|untrusted\.example/);
});
test('expiry warning window rejects a root before expiration', () => {
  assert.equal(inspectTrust(readTrust(), new Date('2061-05-01T00:00:00Z')).checksPassed, false);
});
