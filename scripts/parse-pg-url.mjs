import crypto from 'node:crypto';
import fs from 'node:fs';

const raw = process.env.NEON_OWNER_DATABASE_URL || '';
if (!raw) {
  throw new Error('NEON_OWNER_DATABASE_URL is required');
}
const outputPath = process.env.GITHUB_OUTPUT;
if (!outputPath) {
  throw new Error('GITHUB_OUTPUT is required');
}

const parsed = new URL(raw);
if (parsed.protocol !== 'postgres:' && parsed.protocol !== 'postgresql:') {
  throw new Error(`Unsupported database protocol: ${parsed.protocol}`);
}

const user = decodeURIComponent(parsed.username);
const password = decodeURIComponent(parsed.password);
if (!user || !password) {
  throw new Error('Database URL must include username and password');
}

const dbPath = parsed.pathname.replace(/^\/+/, '');
if (!dbPath) {
  throw new Error('Database URL must include a database name');
}

const port = parsed.port || '5432';
const jdbcUrl = `jdbc:postgresql://${parsed.hostname}:${port}/${dbPath}${parsed.search}`;

const mask = (value) => {
  if (value) {
    console.log(`::add-mask::${value}`);
  }
};
mask(password);

const writeOutput = (key, value) => {
  const delimiter = `EOF_${crypto.randomBytes(8).toString('hex')}`;
  fs.appendFileSync(outputPath, `${key}<<${delimiter}\n${value}\n${delimiter}\n`, 'utf8');
};

writeOutput('jdbc_url', jdbcUrl);
writeOutput('user', user);
writeOutput('password', password);
