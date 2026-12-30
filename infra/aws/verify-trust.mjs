import { X509Certificate, createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const sha256 = (bytes) => createHash('sha256').update(bytes).digest('hex');
const source = 'https://truststore.pki.rds.amazonaws.com/us-east-1/us-east-1-bundle.pem';

/** Offline integrity/validity check; no download, trust-store change or account call. */
export function inspectTrust({ bundle, manifest }, now = new Date()) {
  const errors = [];
  const require = (ok, message) => { if (!ok) errors.push(message); };
  let count = 0;
  try {
    require(Buffer.isBuffer(bundle) && bundle.length > 0 && bundle.length <= 65536, 'Invalid public bundle size');
    require(manifest?.schemaVersion === 1 && manifest.region === 'us-east-1' && manifest.sourceUrl === source, 'Unreviewed trust provenance');
    require(/^\d{4}-\d{2}-\d{2}$/.test(manifest?.retrievedOn ?? '') && Number.isFinite(Date.parse(manifest.retrievedOn))
      && Date.parse(manifest.retrievedOn) <= now.getTime(), 'Invalid retrieval date');
    require(/^[a-f0-9]{64}$/.test(manifest?.sha256 ?? '') && sha256(bundle) === manifest.sha256, 'Public bundle checksum mismatch');
    const pem = bundle.toString('utf8');
    const blocks = pem.match(/-----BEGIN CERTIFICATE-----[\s\S]*?-----END CERTIFICATE-----/g) ?? [];
    require(blocks.length > 0 && pem.replace(/-----BEGIN CERTIFICATE-----[\s\S]*?-----END CERTIFICATE-----/g, '').trim() === '', 'Only public certificate PEM blocks are permitted');
    require(Array.isArray(manifest.certificates) && manifest.certificates.length === blocks.length, 'Certificate inventory mismatch');
    const seen = new Set();
    for (const block of blocks) {
      const certificate = new X509Certificate(block);
      const fingerprint = sha256(certificate.raw);
      const entry = manifest.certificates.find((value) => value.sha256 === fingerprint);
      require(!seen.has(fingerprint), 'Duplicate trust root'); seen.add(fingerprint);
      require(certificate.ca && certificate.subject === certificate.issuer && certificate.verify(certificate.publicKey), 'Only self-signed CA roots are permitted');
      require(entry?.subject === certificate.subject && entry.validFrom === new Date(certificate.validFrom).toISOString()
        && entry.validTo === new Date(certificate.validTo).toISOString(), 'Certificate metadata mismatch');
      require(Number.isFinite(now.getTime()) && Date.parse(certificate.validFrom) <= now.getTime()
        && Date.parse(certificate.validTo) - now.getTime() >= 90 * 86400000, 'Trust root is not valid or has less than 90 days remaining');
      count++;
    }
  } catch {
    errors.push('Cannot validate public trust material');
  }
  return { scope: 'offline-public-trust-only', checksPassed: errors.length === 0, certificateCount: count,
    deploymentReady: false, errors: [...new Set(errors)] };
}

export function readTrust() {
  return { bundle: readFileSync(new URL('../../server/trust/us-east-1-bundle.pem', import.meta.url)),
    manifest: JSON.parse(readFileSync(new URL('../../server/trust/manifest.json', import.meta.url), 'utf8')) };
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    const report = inspectTrust(readTrust());
    process.stdout.write(`${JSON.stringify(report, null, 2)}\n`);
    process.exitCode = report.checksPassed ? 0 : 1;
  } catch {
    console.error('Cannot read the checked-in public trust files'); process.exitCode = 1;
  }
}
