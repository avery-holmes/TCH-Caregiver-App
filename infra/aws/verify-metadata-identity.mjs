import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { resolve } from 'node:path';
import { evaluate } from './verify-proposals.mjs';

const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const ref = (name) => ({ Ref: name });
export function readMetadataIdentity() {
  return JSON.parse(readFileSync(new URL('./metadata-reader.proposal.json', import.meta.url), 'utf8'));
}
export function inspectMetadataIdentity(template) {
  const errors = [];
  const require = (passed, message) => { if (!passed) errors.push(message); };
  const parameters = template.Parameters ?? {};
  require(template.Transform === undefined, 'Unreviewed template macro expansion is not allowed');
  require(parameters.DeploymentApproval?.Default === 'NOT_APPROVED' && parameters.IdentityReview?.Default === 'BLOCKED', 'Identity approval must default off');
  require(parameters.ApprovedSecretResource?.Default === 'UNCONFIGURED' && parameters.MetadataVpcEndpoint?.Default === 'UNCONFIGURED', 'Inventory must default unconfigured');
  require(parameters.ApprovedSecretResource?.AllowedPattern === 'UNCONFIGURED|tch-[a-zA-Z0-9/_+=.@-]{1,150}-[a-zA-Z0-9]{6}'
    && parameters.MetadataVpcEndpoint?.AllowedPattern === 'UNCONFIGURED|vpce-[a-f0-9]{17}', 'Inventory constraints must reject wildcard or partial targets');
  require(same(Object.keys(template.Resources ?? {}), ['MetadataReaderRole']), 'Only the metadata reader role may be proposed');
  const role = template.Resources?.MetadataReaderRole;
  require(role?.Type === 'AWS::IAM::Role' && role.Condition === 'DeployMetadataReader', 'Role must use the reviewed creation gate');
  for (const approved of [false, true]) for (const reviewed of [false, true]) for (const secret of [false, true]) for (const endpoint of [false, true]) for (const region of ['us-east-1', 'us-west-2']) {
    try {
      const enabled = evaluate(template.Conditions?.DeployMetadataReader, {
        DeploymentApproval: approved ? 'EXPLICITLY_APPROVED' : 'NOT_APPROVED', IdentityReview: reviewed ? 'REVIEWED_READY' : 'BLOCKED',
        ApprovedSecretResource: secret ? 'tch-fictional-ABCDEF' : 'UNCONFIGURED', MetadataVpcEndpoint: endpoint ? 'vpce-0123456789abcdef0' : 'UNCONFIGURED', 'AWS::Region': region,
      }, template.Conditions);
      require(enabled === (approved && reviewed && secret && endpoint && region === 'us-east-1'), 'Approval, inventory and region gates must all apply');
    } catch { require(false, 'Unsupported identity gate'); }
  }
  const properties = role?.Properties ?? {};
  require(Object.keys(properties).every((key) => ['Description', 'MaxSessionDuration', 'AssumeRolePolicyDocument', 'Policies'].includes(key)), 'Unreviewed role properties are not allowed');
  require(properties.MaxSessionDuration === 3600 && properties.ManagedPolicyArns === undefined, 'No managed policy or unreviewed session extension');
  const trust = properties.AssumeRolePolicyDocument;
  require(trust?.Version === '2012-10-17' && same(trust.Statement, [{
    Effect: 'Allow', Principal: { Service: 'ecs-tasks.amazonaws.com' }, Action: 'sts:AssumeRole',
    Condition: { StringEquals: { 'aws:SourceAccount': ref('AWS::AccountId') }, ArnLike: { 'aws:SourceArn': { 'Fn::Sub': 'arn:${AWS::Partition}:ecs:${AWS::Region}:${AWS::AccountId}:*' } } },
  }]), 'Trust must be account/region-scoped ECS tasks only');
  const policies = properties.Policies ?? [];
  require(policies.length === 1 && policies[0]?.PolicyDocument?.Version === '2012-10-17', 'Exactly one inline reader policy is required');
  require(same(policies[0]?.PolicyDocument?.Statement, [{
    Effect: 'Allow', Action: ['secretsmanager:DescribeSecret', 'secretsmanager:ListSecretVersionIds'],
    Resource: { 'Fn::Sub': 'arn:${AWS::Partition}:secretsmanager:${AWS::Region}:${AWS::AccountId}:secret:${ApprovedSecretResource}' },
    Condition: { StringEquals: { 'aws:RequestedRegion': 'us-east-1', 'aws:SourceVpce': ref('MetadataVpcEndpoint') } },
  }]), 'Permissions must remain exact-secret metadata only through the approved endpoint');
  return { scope: 'offline-identity-proposal-only', staticChecksPassed: errors.length === 0, deploymentReady: false, errors: [...new Set(errors)] };
}
if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    const report = inspectMetadataIdentity(readMetadataIdentity());
    process.stdout.write(`${JSON.stringify(report, null, 2)}\n`);
    process.exitCode = report.staticChecksPassed ? process.argv.includes('--release-check') ? 2 : 0 : 1;
  } catch { console.error('Cannot inspect the local metadata identity proposal.'); process.exitCode = 1; }
}
