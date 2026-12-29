import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { inspectProposals, readProposals } from './verify-proposals.mjs';

test('safe defaults pass static preparation while deployment stays blocked', () => {
  const result = inspectProposals(readProposals());
  assert.deepEqual(result.errors, []);
  assert.equal(result.staticChecksPassed, true);
  assert.equal(result.deploymentReady, false);
  assert.ok(result.unverifiedGates.length > 0);
});

test('CLI static success cannot be mistaken for release approval', () => {
  const file = fileURLToPath(new URL('./verify-proposals.mjs', import.meta.url));
  for (const [args, status] of [[[], 0], [['--release-check'], 2]]) {
    const result = spawnSync(process.execPath, [file, ...args], { encoding: 'utf8' });
    assert.equal(result.status, status, result.stderr);
    const report = JSON.parse(result.stdout);
    assert.equal(report.staticChecksPassed, true);
    assert.equal(report.deploymentReady, false);
  }
});

const regressions = [
  ['unreviewed origin substitution', (p) => { p.service.Resources.ExpressService.Properties.PrimaryContainer.Environment.find(e => e.Name === 'TCH_ALLOWED_ORIGIN').Value = 'http://localhost:8083'; }, /HTTPS origin/],
  ['implicit proxy trust', (p) => { p.service.Resources.ExpressService.Properties.PrimaryContainer.Environment.find(e => e.Name === 'SERVER_FORWARD_HEADERS_STRATEGY').Value = 'framework'; }, /forwarded headers/],
  ['nonsecure cookies', (p) => { p.service.Resources.ExpressService.Properties.PrimaryContainer.Environment.find(e => e.Name === 'SERVER_SERVLET_SESSION_COOKIE_SECURE').Value = 'false'; }, /Secure session/],
  ['local profile bypass', (p) => { p.service.Resources.ExpressService.Properties.PrimaryContainer.Environment.find(e => e.Name === 'SPRING_PROFILES_ACTIVE').Value = 'local,aws,shared-session'; }, /local bypass/],
  ['enabled approval default', (p) => { p.data.Parameters.DeploymentApproval.Default = 'EXPLICITLY_APPROVED'; }, /approval must default off/],
  ['enabled readiness default', (p) => { p.service.Parameters.RuntimeReadiness.Default = 'REVIEWED_READY'; }, /readiness must default blocked/],
  ['missing second gate', (p) => { p.data.Conditions.CreateReviewedDataResources['Fn::And'].splice(1, 1); }, /gates must all apply/],
  ['ungated added resource', (p) => { p.data.Resources.Unreviewed = { Type: 'AWS::S3::Bucket' }; }, /missing or unsupported gate/],
  ['ungated output', (p) => { delete p.data.Outputs.DatabaseHost.Condition; }, /missing or unsupported gate/],
  ['unknown gate reference', (p) => { p.service.Conditions.CreateReviewedService = { 'Fn::Equals': [{ Ref: 'Unknown' }, 'yes'] }; }, /unsupported gate/],
  ['public database', (p) => { p.data.Resources.Database.Properties.PubliclyAccessible = true; }, /private, encrypted/],
  ['unencrypted database', (p) => { p.data.Resources.Database.Properties.StorageEncrypted = false; }, /private, encrypted/],
  ['short backup retention', (p) => { p.data.Resources.Database.Properties.BackupRetentionPeriod = 1; }, /seven-day backups/],
  ['TLS requirement removed', (p) => { p.data.Resources.DatabaseParameters.Properties.Parameters['rds.force_ssl'] = '0'; }, /TLS-required/],
  ['broad database ingress', (p) => { p.data.Resources.DatabaseSecurityGroup.Properties.SecurityGroupIngress.push({ IpProtocol: 'tcp', FromPort: 5432, ToPort: 5432, CidrIp: '0.0.0.0/0' }); }, /only app and migration/],
  ['embedded master password', (p) => { p.data.Resources.Database.Properties.MasterUserPassword = 'fictional-test-password'; }, /managed master/],
  ['embedded runtime password', (p) => { const target = p.data.Resources.RuntimeDatabaseSecret.Properties.GenerateSecretString; target.SecretStringTemplate = JSON.stringify({ ...JSON.parse(target.SecretStringTemplate), password: 'fictional-test-password' }); }, /never embed a password/],
  ['plaintext app credential', (p) => { p.service.Resources.ExpressService.Properties.PrimaryContainer.Environment.push({ Name: 'TCH_DATABASE_PASSWORD', Value: 'fictional-test-password' }); }, /environment literals/],
  ['mutable release tags', (p) => { p.data.Resources.Images.Properties.ImageTagMutability = 'MUTABLE'; }, /immutable, encrypted/],
  ['force-deleted repository', (p) => { p.data.Resources.Images.Properties.EmptyOnDelete = true; }, /immutable, encrypted/],
  ['deleted recovery snapshot', (p) => { p.data.Resources.Database.DeletionPolicy = 'Delete'; }, /retain recovery/],
  ['release image expiration', (p) => { const target = p.data.Resources.Images.Properties.LifecyclePolicy; const policy = JSON.parse(target.LifecyclePolicyText); policy.rules[0].selection.tagStatus = 'any'; target.LifecyclePolicyText = JSON.stringify(policy); }, /retain tagged release/],
  ['embedded session password', (p) => { p.data.Resources.SessionDatabaseSecret.Properties.SecretString = 'fictional-test-password'; }, /never embed a password/],
  ['reused app secret for sessions', (p) => { p.service.Resources.ExpressService.Properties.PrimaryContainer.Secrets[3].ValueFrom['Fn::Sub'] = '${RuntimeSecretArn}:password::'; }, /distinct reviewed runtime\/session/],
  ['unverified session TLS', (p) => { const item = p.service.Resources.ExpressService.Properties.PrimaryContainer.Environment.find(e => e.Name === 'TCH_SESSION_DATABASE_URL'); item.Value['Fn::Sub'] = item.Value['Fn::Sub'].replace('verify-full', 'require'); }, /both database URLs/],
  ['unreviewed health path', (p) => { p.service.Resources.ExpressService.Properties.HealthCheckPath = '/api/session/me'; }, /status-only readiness/],
  ['missing secret separation rule', (p) => { delete p.service.Rules.DistinctRuntimeSecrets; }, /distinct runtime and session secret parameters/],
];
for (const [name, mutate, expected] of regressions) {
  test(`reject ${name} without exposing credential values`, () => {
    const proposals = readProposals();
    mutate(proposals);
    const result = inspectProposals(proposals);
    assert.equal(result.staticChecksPassed, false);
    assert.match(result.errors.join('\n'), expected);
    assert.doesNotMatch(JSON.stringify(result), /fictional-test-password/);
    assert.equal(result.deploymentReady, false);
  });
}
