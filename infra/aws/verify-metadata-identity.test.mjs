import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { inspectMetadataIdentity, readMetadataIdentity } from './verify-metadata-identity.mjs';

test('reviewed metadata policy passes static checks while deployment stays blocked', () => {
  assert.deepEqual(inspectMetadataIdentity(readMetadataIdentity()), { scope: 'offline-identity-proposal-only', staticChecksPassed: true, deploymentReady: false, errors: [] });
});
const mutations = {
  'template macro expansion': (t) => { t.Transform = 'UnreviewedMacro'; },
  'ungated role': (t) => { delete t.Resources.MetadataReaderRole.Condition; },
  'extra resource': (t) => { t.Resources.Extra = { Type: 'AWS::IAM::User' }; },
  'wildcard actions': (t) => { t.Resources.MetadataReaderRole.Properties.Policies[0].PolicyDocument.Statement[0].Action = ['secretsmanager:*']; },
  'secret value read': (t) => { t.Resources.MetadataReaderRole.Properties.Policies[0].PolicyDocument.Statement[0].Action.push('secretsmanager:GetSecretValue'); },
  'wildcard secret': (t) => { t.Resources.MetadataReaderRole.Properties.Policies[0].PolicyDocument.Statement[0].Resource = '*'; },
  'missing endpoint': (t) => { delete t.Resources.MetadataReaderRole.Properties.Policies[0].PolicyDocument.Statement[0].Condition.StringEquals['aws:SourceVpce']; },
  'broad trust': (t) => { t.Resources.MetadataReaderRole.Properties.AssumeRolePolicyDocument.Statement[0].Principal = { AWS: '*' }; },
  'missing source account': (t) => { delete t.Resources.MetadataReaderRole.Properties.AssumeRolePolicyDocument.Statement[0].Condition.StringEquals; },
  'extra managed permissions': (t) => { t.Resources.MetadataReaderRole.Properties.ManagedPolicyArns = ['arn:aws:iam::aws:policy/AdministratorAccess']; },
  'gate bypass': (t) => { t.Conditions.DeployMetadataReader = { 'Fn::Equals': [1, 1] }; },
  'broad target pattern': (t) => { t.Parameters.ApprovedSecretResource.AllowedPattern = '.*'; },
  'approval enabled by default': (t) => { t.Parameters.DeploymentApproval.Default = 'EXPLICITLY_APPROVED'; },
};
for (const [name, mutate] of Object.entries(mutations)) test(`reject ${name}`, () => {
  const template = readMetadataIdentity(); mutate(template); const report = inspectMetadataIdentity(template);
  assert.equal(report.staticChecksPassed, false); assert.equal(report.deploymentReady, false); assert.ok(report.errors.length > 0);
});
test('release check cannot authorize cloud use', () => {
  const result = spawnSync(process.execPath, [fileURLToPath(new URL('./verify-metadata-identity.mjs', import.meta.url)), '--release-check'], { encoding: 'utf8' });
  assert.equal(result.status, 2); assert.equal(JSON.parse(result.stdout).deploymentReady, false);
});
