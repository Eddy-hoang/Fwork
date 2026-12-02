import assert from "node:assert/strict";
import { randomUUID } from "node:crypto";

const site = new URL(process.env.FWORK_SMOKE_WEB_URL || "http://127.0.0.1:3000");
const backend = new URL(process.env.FWORK_SMOKE_BACKEND_URL || "http://127.0.0.1:8080");
for (const url of [site, backend]) {
  assert(["127.0.0.1", "localhost", "[::1]"].includes(url.hostname), "Use a disposable local stack");
}

const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
async function probe(url) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 5000);
  try {
    return await fetch(url, { signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
}

const healthDeadline = Date.now() + 120_000;
for (;;) {
  try {
    const response = await probe(new URL("/actuator/health", backend));
    if (response.ok && (await response.json()).status === "UP") {
      const proxy = await probe(new URL("/api/auth/me", site));
      if ([200, 401, 403].includes(proxy.status)) break;
    }
  } catch {
    // The server may still be starting.
  }
  assert(Date.now() < healthDeadline, "Backend did not become healthy");
  await delay(1000);
}

const page = await fetch(new URL("/dashboard", site), { signal: AbortSignal.timeout(10000) });
assert.equal(page.status, 200);
assert.match(page.headers.get("content-type"), /text\/html/);

function api(token) {
  return async (method, path, body, expected = 200) => {
    const response = await fetch(new URL("/api" + path, site), {
      method,
      headers: { "Content-Type": "application/json", ...(token && { Authorization: `Bearer ${token}` }) },
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(15000),
    });
    assert.equal(response.status, expected, `${method} ${path}`);
    return (await response.json()).data;
  };
}

async function register(name) {
  const email = `${randomUUID()}@example.invalid`;
  const session = await api()("POST", "/auth/register", { name, email, password: randomUUID() }, 201);
  return { email, session };
}

const [owner, member] = await Promise.all([register("Smoke account"), register("Smoke account")]);
const write = api(owner.session.accessToken);
assert.equal((await write("GET", "/auth/me")).email, owner.email);
const workspace = await write("POST", "/workspaces", { name: `Smoke workspace ${randomUUID()}` }, 201);
const board = await write("POST", "/boards", { workspaceId: workspace.id, title: "Smoke board" }, 201);
const columns = await write("GET", `/boards/${board.id}/columns`);
assert.deepEqual(columns.map((column) => column.name), ["Todo", "In Progress", "Review", "Done"]);
await write("POST", `/workspaces/${workspace.id}/members`, { email: member.email, role: "MEMBER" }, 201);
assert.equal((await api(member.session.accessToken)("GET", `/boards/${board.id}`)).id, board.id);

const wsUrl = new URL("/ws", site);
wsUrl.protocol = "ws:";
const clients = [];
async function subscribe(token) {
  const socket = new WebSocket(wsUrl);
  clients.push(socket);
  const inbox = [];
  socket.addEventListener("message", ({ data }) => inbox.push(...data.split("\0").filter(Boolean)));
  const waitFor = async (predicate) => {
    for (let elapsed = 0; elapsed < 10000; elapsed += 100) {
      const index = inbox.findIndex(predicate);
      if (index !== -1) return inbox.splice(index, 1)[0];
      assert.notEqual(socket.readyState, WebSocket.CLOSED, "WebSocket closed unexpectedly");
      await delay(100);
    }
    assert.fail("Timed out waiting for STOMP message");
  };
  socket.addEventListener("open", () => socket.send(
    `CONNECT\naccept-version:1.2\nhost:${site.hostname}\nAuthorization:Bearer ${token}\n\n\0`
  ), { once: true });
  await waitFor((message) => message.startsWith("CONNECTED"));
  socket.send(`SUBSCRIBE\nid:board\ndestination:/topic/boards/${board.id}\nack:auto\n\n\0`);
  return {
    close: () => socket.close(),
    event: async (eventType, id) => {
      const message = await waitFor((frame) => frame.startsWith("MESSAGE")
        && frame.includes(eventType) && frame.includes(id));
      const body = JSON.parse(message.slice(message.indexOf("\n\n") + 2));
      assert.equal(body.boardId, board.id);
      assert.equal(body.eventType, eventType);
      return body;
    },
    assertNoEvent: async (eventType, id) => {
      await delay(750);
      assert(!inbox.some((frame) => frame.startsWith("MESSAGE") && frame.includes(eventType) && frame.includes(id)));
    },
  };
}

try {
  const first = await subscribe(owner.session.accessToken);
  const second = await subscribe(member.session.accessToken);
  await delay(300);
  const task = await write("POST", `/columns/${columns[0].id}/tasks`, { title: "Smoke task", position: 0 }, 201);
  await Promise.all([first.event("TASK_CREATED", task.id), second.event("TASK_CREATED", task.id)]);

  second.close();
  const reconnected = await subscribe(member.session.accessToken);
  await delay(300);
  await write("PATCH", `/tasks/${task.id}`, { title: "Smoke task updated" });
  await Promise.all([first.event("TASK_UPDATED", task.id), reconnected.event("TASK_UPDATED", task.id)]);

  await write("PATCH", `/tasks/${task.id}/move`, { targetColumnId: columns[1].id, targetPosition: 0 });
  const moved = await Promise.all([first.event("TASK_MOVED", task.id), reconnected.event("TASK_MOVED", task.id)]);
  assert(moved.every((message) => message.payload.columnId === columns[1].id));
  assert.equal((await write("GET", `/tasks/${task.id}`)).columnId, columns[1].id);
  await write("DELETE", `/workspaces/${workspace.id}/members/${member.session.user.id}`);
  await write("PATCH", `/tasks/${task.id}`, { title: "Post-removal update" });
  await first.event("TASK_UPDATED", task.id);
  await reconnected.assertNoEvent("TASK_UPDATED", task.id);
  await write("DELETE", `/tasks/${task.id}`);
  await write("GET", `/tasks/${task.id}`, undefined, 404);
  console.log("PASS health, SPA, REST, STOMP reconnect and membership removal, task create/update/move, and REST archive");
} finally {
  clients.forEach((socket) => socket.close());
}
