import { spawn } from 'node:child_process';
import { existsSync } from 'node:fs';
import { readFile } from 'node:fs/promises';
import net from 'node:net';
import { dirname, isAbsolute, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '../../../');

export function generatedProjectPath(runId) {
  const configuredRoot = process.env.FACTORY_E2E_WORKSPACE_ROOT || process.env.FACTORY_WORKSPACE_ROOT;
  const workspaceRoot = configuredRoot
    ? (isAbsolute(configuredRoot) ? configuredRoot : resolve(repoRoot, configuredRoot))
    : join(repoRoot, 'output-projects');
  return { workspaceRoot: resolve(workspaceRoot), projectRoot: resolve(workspaceRoot, runId) };
}

export async function startGeneratedApp(runId, apiHealthPath, { prepareProject } = {}) {
  const { workspaceRoot, projectRoot } = generatedProjectPath(runId);
  if (!projectRoot.startsWith(resolve(workspaceRoot)) || !existsSync(join(projectRoot, 'backend', 'pom.xml'))
      || !existsSync(join(projectRoot, 'frontend', 'package.json'))) {
    throw new Error(`Generated project for run ${runId} is missing under ${projectRoot}. Set FACTORY_E2E_WORKSPACE_ROOT if the factory uses another workspace root.`);
  }
  if (!apiHealthPath) apiHealthPath = await collectionPath(projectRoot);
  if (prepareProject) await prepareProject(projectRoot);

  const apiPort = await freePort();
  const uiPort = await freePort();
  const processes = [];
  const apiURL = `http://127.0.0.1:${apiPort}`;
  const uiURL = `http://127.0.0.1:${uiPort}`;
  const api = spawnLogged('mvn', ['-B', '-f', 'backend/pom.xml', 'spring-boot:run'], {
    cwd: projectRoot,
    env: { ...process.env, SERVER_PORT: String(apiPort), FACTORY_DB_URL: `jdbc:h2:mem:manupedia-${runId};DB_CLOSE_DELAY=-1` },
  });
  processes.push(api);
  try {
    await waitForHttp(`${apiURL}${apiHealthPath}`, api, 'generated Spring Boot app', 240_000);

    const frontendRoot = join(projectRoot, 'frontend');
    if (!existsSync(join(frontendRoot, 'node_modules', '.bin', 'vite'))) {
      await runCommand('npm', ['ci'], { cwd: frontendRoot, env: process.env }, 'install generated frontend dependencies');
    }
    const frontend = spawnLogged('npm', ['run', 'dev', '--', '--host', '127.0.0.1', '--port', String(uiPort), '--strictPort'], {
      cwd: frontendRoot,
      env: { ...process.env, FACTORY_APP_API_URL: apiURL },
    });
    processes.push(frontend);
    await waitForHttp(uiURL, frontend, 'generated Vite app', 90_000);

    return {
      projectRoot,
      apiURL,
      uiURL,
      async stop() { await stopAll(processes); },
    };
  } catch (error) {
    await stopAll(processes);
    throw error;
  }
}

export async function seedGeneratedCollection(request, app, entityName, records) {
  const plan = JSON.parse(await readFile(join(app.projectRoot, '.factory', 'plan.json'), 'utf8'));
  const entity = plan.entities?.find((item) => item.name.toLowerCase() === entityName.toLowerCase());
  if (!entity) throw new Error(`Generated plan does not contain entity ${entityName}.`);
  const operations = plan.apiOperations?.filter((item) => item.entity.toLowerCase() === entity.name.toLowerCase()) || [];
  const list = operations.find((item) => item.method.toUpperCase() === 'GET' && !item.path.includes('{'));
  const create = operations.find((item) => item.method.toUpperCase() === 'POST' && !item.path.includes('{'));
  if (!list || !create) throw new Error(`Generated plan is missing collection GET/POST operations for ${entity.name}.`);
  for (const record of records) {
    const response = await request.post(`${app.apiURL}${create.path}`, { data: record });
    if (!response.ok()) throw new Error(`Could not seed ${entity.name}: HTTP ${response.status()} ${await response.text()}`);
  }
  return getGeneratedCollection(request, app, entityName);
}

export async function getGeneratedCollection(request, app, entityName) {
  const plan = JSON.parse(await readFile(join(app.projectRoot, '.factory', 'plan.json'), 'utf8'));
  const entity = plan.entities?.find((item) => item.name.toLowerCase() === entityName.toLowerCase());
  if (!entity) throw new Error(`Generated plan does not contain entity ${entityName}.`);
  const operations = plan.apiOperations?.filter((item) => item.entity.toLowerCase() === entity.name.toLowerCase()) || [];
  const list = operations.find((item) => item.method.toUpperCase() === 'GET' && !item.path.includes('{'));
  if (!list) throw new Error(`Generated plan is missing collection GET for ${entity.name}.`);
  const response = await request.get(`${app.apiURL}${list.path}`);
  if (!response.ok()) throw new Error(`Could not list ${entity.name}: HTTP ${response.status()} ${await response.text()}`);
  return { entity, path: list.path, records: await response.json() };
}

async function collectionPath(projectRoot) {
  const plan = JSON.parse(await readFile(join(projectRoot, '.factory', 'plan.json'), 'utf8'));
  const operation = plan.apiOperations?.find((item) => item.method.toUpperCase() === 'GET' && !item.path.includes('{'));
  if (!operation) throw new Error(`Generated plan in ${projectRoot} has no collection GET operation.`);
  return operation.path;
}

function spawnLogged(command, args, options) {
  const { detached = true, ...spawnOptions } = options;
  const child = spawn(command, args, { ...spawnOptions, detached, stdio: ['ignore', 'pipe', 'pipe'] });
  child.logTail = '';
  const collect = (chunk) => {
    child.logTail = (child.logTail + chunk.toString()).slice(-6000);
  };
  child.stdout.on('data', collect);
  child.stderr.on('data', collect);
  return child;
}

async function runCommand(command, args, options, label) {
  const child = spawnLogged(command, args, { ...options, detached: false });
  await new Promise((resolvePromise, rejectPromise) => {
    child.once('error', rejectPromise);
    child.once('exit', (code) => code === 0
      ? resolvePromise()
      : rejectPromise(new Error(`${label} exited with status ${code}:\n${child.logTail}`)));
  });
}

async function waitForHttp(url, child, label, timeoutMs) {
  const deadline = Date.now() + timeoutMs;
  let lastError = 'no response yet';
  while (Date.now() < deadline) {
    if (child.exitCode !== null) throw new Error(`${label} exited with status ${child.exitCode}:\n${child.logTail}`);
    try {
      const response = await fetch(url, { signal: AbortSignal.timeout(3_000) });
      if (response.ok) return;
      lastError = `HTTP ${response.status}`;
    } catch (error) { lastError = error.message; }
    await new Promise((resolvePromise) => setTimeout(resolvePromise, 1_000));
  }
  throw new Error(`${label} did not become ready at ${url} (${lastError}).\n${child.logTail}`);
}

function freePort() {
  return new Promise((resolvePromise, rejectPromise) => {
    const server = net.createServer();
    server.once('error', rejectPromise);
    server.listen(0, '127.0.0.1', () => {
      const port = server.address().port;
      server.close((error) => error ? rejectPromise(error) : resolvePromise(port));
    });
  });
}

async function stopAll(processes) {
  for (const child of [...processes].reverse()) {
    if (child.exitCode !== null || child.signalCode !== null) continue;
    try {
      if (child.pid) process.kill(-child.pid, 'SIGTERM');
      else child.kill('SIGTERM');
    } catch { child.kill('SIGTERM'); }
  }
  await Promise.all(processes.map((child) => new Promise((resolvePromise) => {
    if (child.exitCode !== null || child.signalCode !== null) return resolvePromise();
    const timer = setTimeout(() => {
      try {
        if (child.pid) process.kill(-child.pid, 'SIGKILL');
        else child.kill('SIGKILL');
      } catch { child.kill('SIGKILL'); }
      resolvePromise();
    }, 8_000);
    child.once('exit', () => { clearTimeout(timer); resolvePromise(); });
  })));
}
