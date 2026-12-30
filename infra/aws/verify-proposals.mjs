import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { resolve } from 'node:path';

const ref = (name) => ({ Ref: name });
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);

// Deliberately small: unsupported expressions fail rather than being assumed safe.
export function evaluate(expression, values, conditions, seen = new Set()) {
  if (typeof expression === 'string') return expression;
  if (!expression || typeof expression !== 'object') throw Error('Unsupported condition');
  const entries = Object.entries(expression);
  if (entries.length !== 1) throw Error('Unsupported condition');
  const [operator, operands] = entries[0];
  if (operator === 'Ref' && Object.hasOwn(values, operands)) return values[operands];
  if (operator === 'Condition' && !seen.has(operands) && conditions[operands]) {
    return evaluate(conditions[operands], values, conditions, new Set([...seen, operands]));
  }
  if (!Array.isArray(operands)) throw Error('Unsupported condition');
  const results = operands.map((value) => evaluate(value, values, conditions, seen));
  if (operator === 'Fn::Equals' && results.length === 2) return results[0] === results[1];
  if (operator === 'Fn::And' && results.length >= 2 && results.every((v) => typeof v === 'boolean')) return results.every(Boolean);
  if (operator === 'Fn::Or' && results.length >= 2 && results.every((v) => typeof v === 'boolean')) return results.some(Boolean);
  if (operator === 'Fn::Not' && results.length === 1 && typeof results[0] === 'boolean') return !results[0];
  throw Error('Unsupported condition');
}

/** Repository-specific guardrails, complemented by cfn-lint; no AWS calls or readiness attestation. */
export function inspectProposals({ data, service }) {
  const errors = [];
  const require = (test, message) => { if (!test) errors.push(message); };
  for (const [name, template] of Object.entries({ data, service })) {
    require(template.Parameters?.DeploymentApproval?.Default === 'NOT_APPROVED', `${name}: approval must default off`);
    require(template.Parameters?.RuntimeReadiness?.Default === 'BLOCKED', `${name}: readiness must default blocked`);
    require(template.Metadata?.['TCH::ReviewStatus']?.status === 'NOT_DEPLOYMENT_READY', `${name}: retain blocked review status`);
    const entries = [...Object.entries(template.Resources ?? {}), ...Object.entries(template.Outputs ?? {})];
    for (const [id, resource] of entries) {
      for (const approved of [false, true]) for (const ready of [false, true]) for (const region of ['us-east-1', 'us-west-2']) {
        try {
          const enabled = evaluate(template.Conditions?.[resource.Condition], {
            DeploymentApproval: approved ? 'EXPLICITLY_APPROVED' : 'NOT_APPROVED',
            RuntimeReadiness: ready ? 'REVIEWED_READY' : 'BLOCKED',
            'AWS::Region': region,
          }, template.Conditions);
          require(enabled === (approved && ready && region === 'us-east-1'), `${name}/${id}: approval, readiness and region gates must all apply`);
        } catch {
          require(false, `${name}/${id}: missing or unsupported gate`);
        }
      }
    }
  }
  const resources = data.Resources ?? {};
  const db = resources.Database?.Properties ?? {};
  require(resources.Database?.Type === 'AWS::RDS::DBInstance', 'data: expected RDS resource');
  require(db.PubliclyAccessible === false && db.StorageEncrypted === true && db.DeletionProtection === true, 'database: private, encrypted and deletion-protected required');
  require(Number.isInteger(db.BackupRetentionPeriod) && db.BackupRetentionPeriod >= 7, 'database: seven-day backups required');
  require(db.ManageMasterUserPassword === true && !Object.hasOwn(db, 'MasterUserPassword'), 'database: managed master password required');
  require(same(db.KmsKeyId, ref('EncryptionKeyArn')), 'database: reviewed encryption key required');
  require(same(db.DBSubnetGroupName, ref('DatabaseSubnetGroup')), 'database: reviewed subnet group required');
  require(same(resources.DatabaseSubnetGroup?.Properties?.SubnetIds, ref('IsolatedDatabaseSubnets')), 'database: isolated subnet parameters required');
  require(same(db.DBParameterGroupName, ref('DatabaseParameters')) && resources.DatabaseParameters?.Properties?.Parameters?.['rds.force_ssl'] === '1', 'database: attached TLS-required parameters required');
  require(same(db.VPCSecurityGroups, [{ 'Fn::GetAtt': ['DatabaseSecurityGroup', 'GroupId'] }]), 'database: restricted security group required');
  const ingress = resources.DatabaseSecurityGroup?.Properties?.SecurityGroupIngress;
  require(Array.isArray(ingress) && ingress.length === 2 && ['ApplicationSecurityGroup', 'MigrationSecurityGroup'].every((name) => ingress.some((rule) => same(rule, {
    IpProtocol: 'tcp', FromPort: 5432, ToPort: 5432, SourceSecurityGroupId: ref(name),
  }))), 'database: only app and migration security groups may enter port 5432');
  for (const [id, policy] of [['Database', 'Snapshot'], ['RuntimeDatabaseSecret', 'Retain'], ['SessionDatabaseSecret', 'Retain'], ['Images', 'Retain']]) {
    require(resources[id]?.DeletionPolicy === policy && resources[id]?.UpdateReplacePolicy === policy, `${id}: retain recovery resources on removal/replacement`);
  }
  for (const [name, username] of [['RuntimeDatabaseSecret', 'tch_app_login_a'], ['SessionDatabaseSecret', 'tch_session_login_a']]) {
    const secret = resources[name]?.Properties ?? {};
    let seed;
    try { seed = JSON.parse(secret.GenerateSecretString?.SecretStringTemplate); } catch { /* handled below */ }
    require(!Object.hasOwn(secret, 'SecretString') && same(seed, { username }) && secret.GenerateSecretString?.GenerateStringKey === 'password' && secret.GenerateSecretString?.PasswordLength >= 32 && same(secret.KmsKeyId, ref('EncryptionKeyArn')), `${name}: generate encrypted login credentials; never embed a password`);
  }
  const images = resources.Images?.Properties ?? {};
  require(images.ImageTagMutability === 'IMMUTABLE' && images.EmptyOnDelete === false && images.EncryptionConfiguration?.EncryptionType === 'AES256' && !images.RepositoryPolicyText, 'images: immutable, encrypted, retained repository without an unreviewed access policy required');
  let lifecycle;
  try { lifecycle = JSON.parse(images.LifecyclePolicy?.LifecyclePolicyText); } catch { /* handled below */ }
  require(lifecycle?.rules?.length > 0 && lifecycle.rules.every((rule) => rule.selection?.tagStatus === 'untagged'), 'images: lifecycle must retain tagged release images');
  const app = service.Resources?.ExpressService?.Properties ?? {};
  const container = app.PrimaryContainer ?? {};
  const environment = container.Environment ?? [];
  require(same(environment.filter(e => e.Name === 'TCH_ALLOWED_ORIGIN'), [{ Name: 'TCH_ALLOWED_ORIGIN', Value: ref('AllowedBrowserOrigin') }])
    && service.Parameters?.AllowedBrowserOrigin?.AllowedPattern === 'https://[a-zA-Z0-9.-]+', 'service: preserve the reviewed HTTPS origin reference and constraint');
  require(same(environment.filter(e => e.Name === 'SERVER_FORWARD_HEADERS_STRATEGY'), [{ Name: 'SERVER_FORWARD_HEADERS_STRATEGY', Value: 'none' }]), 'service: forwarded headers must remain untrusted until ingress review');
  require(same(environment.filter(e => e.Name === 'SERVER_SERVLET_SESSION_COOKIE_SECURE'), [{ Name: 'SERVER_SERVLET_SESSION_COOKIE_SECURE', Value: 'true' }]), 'service: Secure session cookies must be explicit');
  require(same(environment.filter(e => e.Name === 'SPRING_PROFILES_ACTIVE'), [{ Name: 'SPRING_PROFILES_ACTIVE', Value: 'aws,shared-session' }]), 'service: preserve the blocked hosted profile; never add a local bypass');
  for (const [name, schema] of [['TCH_DATABASE_URL', 'public'], ['TCH_SESSION_DATABASE_URL', 'tch_sessions']]) {
    const url = environment.find((entry) => entry.Name === name)?.Value?.['Fn::Sub'];
    require(url === 'jdbc:postgresql://${DatabaseHost}:5432/tch_beta?sslmode=verify-full&sslrootcert=/app/rds-ca.pem&currentSchema=' + schema + '&connectTimeout=5&socketTimeout=10', 'service: both database URLs require reviewed hostname/CA verification, schema and bounded timeouts');
  }
  require(app.HealthCheckPath === '/internal/ready' && environment.some((e) => e.Name === 'TCH_READINESS_ENABLED' && e.Value === 'true'), 'service: use the reviewed status-only readiness contract');
  require(!environment.some((entry) => /PASSWORD|SECRET|TOKEN/i.test(entry.Name)), 'service: credentials belong in secret references, not environment literals');
  require(same(container.Secrets, [
    { Name: 'TCH_DATABASE_USERNAME', ValueFrom: { 'Fn::Sub': '${RuntimeSecretArn}:username::' } },
    { Name: 'TCH_DATABASE_PASSWORD', ValueFrom: { 'Fn::Sub': '${RuntimeSecretArn}:password::' } },
    { Name: 'TCH_SESSION_DATABASE_USERNAME', ValueFrom: { 'Fn::Sub': '${SessionSecretArn}:username::' } },
    { Name: 'TCH_SESSION_DATABASE_PASSWORD', ValueFrom: { 'Fn::Sub': '${SessionSecretArn}:password::' } },
  ]), 'service: inject only distinct reviewed runtime/session credential selectors');
  require(same(service.Rules?.DistinctRuntimeSecrets?.Assertions?.[0]?.Assert, { 'Fn::Not': [{ 'Fn::Equals': [ref('RuntimeSecretArn'), ref('SessionSecretArn')] }] }), 'service: require distinct runtime and session secret parameters');
  require(same(container.Image, ref('ImageUri')) && service.Parameters?.ImageUri?.AllowedPattern?.endsWith('@sha256:[a-f0-9]{64}'), 'service: deploy reviewed image digests');
  require(app.ScalingTarget?.MinTaskCount === 1 && app.ScalingTarget?.MaxTaskCount === 1, 'service: preserve reviewed task bound; shared sessions still required');
  return {
    scope: 'static-preparation-only',
    staticChecksPassed: errors.length === 0,
    deploymentReady: false,
    errors: [...new Set(errors)],
    unverifiedGates: [
      'Explicit paid-resource and deployment approval, current cost/region/quota review',
      'Actual subnet routes, security groups, IAM/KMS permissions and registry scanning',
      'Separate migration/runtime grants, credential bootstrap and rotation',
      'Hosted session durability, startup guard, readiness, CA bundle and secure proxy/cookies',
      'Approved RDS encrypted backup/PITR restore drill and monitoring/budget alerts',
      'Physical-device distribution and privacy/security release review',
    ],
  };
}

export function readProposals() {
  const read = (file) => JSON.parse(readFileSync(new URL(file, import.meta.url), 'utf8'));
  return { data: read('./data-image.proposal.json'), service: read('./express-service.proposal.json') };
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    const report = inspectProposals(readProposals());
    process.stdout.write(`${JSON.stringify(report, null, 2)}\n`);
    process.exitCode = !report.staticChecksPassed ? 1 : process.argv.includes('--release-check') ? 2 : 0;
  } catch {
    console.error('Cannot inspect the local proposal files. Check JSON syntax and expected resources.');
    process.exitCode = 1;
  }
}
