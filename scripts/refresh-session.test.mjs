import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import { SourceTextModule, SyntheticModule, createContext } from "node:vm";

const source = await readFile(new URL("../frontend/src/lib/api.js", import.meta.url), "utf8");

test("two tabs share one refresh and reuse the rotated access token", async () => {
  const storage = new Map([
    ["kanban_token", "old-access"],
    ["kanban_refresh_token", "old-refresh"],
  ]);
  const localStorage = {
    getItem: (key) => storage.get(key) ?? null,
    setItem: (key, value) => storage.set(key, value),
    removeItem: (key) => storage.delete(key),
  };
  let queue = Promise.resolve();
  let postCount = 0;
  let dropResponse = false;
  let disconnects = 0;

  const locks = {
    request: (name, callback) => {
      assert.equal(name, "fwork-refresh-session");
      const task = queue.then(callback);
      queue = task.catch(() => {});
      return task;
    },
  };

  async function newTab() {
    let requestInterceptor;
    let responseInterceptor;
    const client = Object.assign(async (config) => requestInterceptor(config), {
      defaults: { baseURL: "/api", timeout: 15000 },
      interceptors: {
        request: { use: (callback) => { requestInterceptor = callback; } },
        response: { use: (_, callback) => { responseInterceptor = callback; } },
      },
    });
    const axios = {
      create: () => client,
      post: async (_, body) => {
        assert.equal(body.refreshToken, "old-refresh");
        postCount++;
        if (dropResponse) throw new Error("Response lost");
        return { data: { data: { accessToken: "new-access", refreshToken: "new-refresh" } } };
      },
    };

    const context = createContext({ localStorage, navigator: { locks }, window: { location: { pathname: "/login" } } });
    const api = new SourceTextModule(source, {
      context,
      initializeImportMeta: (meta) => { meta.env = {}; },
    });
    await api.link((specifier) => {
      const exports = specifier === "axios" ? { default: axios } : {
        disconnectSocket: () => { disconnects++; },
      };
      return new SyntheticModule(Object.keys(exports), function () {
        for (const [name, value] of Object.entries(exports)) this.setExport(name, value);
      }, { context });
    });
    await api.evaluate();
    const config = requestInterceptor({ url: "/workspaces", headers: {} });
    return () => responseInterceptor({ config, response: { status: 401 } });
  }

  const first = await newTab();
  const second = await newTab();
  const responses = await Promise.all([first(), second()]);
  assert.equal(postCount, 1);
  assert.equal(storage.get("kanban_refresh_token"), "new-refresh");
  assert.ok(responses.every((response) => response.headers.Authorization === "Bearer new-access"));
  assert.equal(disconnects, 0);

  storage.set("kanban_token", "old-access");
  storage.set("kanban_refresh_token", "old-refresh");
  dropResponse = true;
  const uncertain = await newTab();
  const retry = await newTab();
  await assert.rejects(uncertain(), /Response lost/);
  await assert.rejects(retry(), /Sign in again/);
  assert.equal(postCount, 2, "a lost response must not be followed by another use of the token");
  assert.equal(disconnects, 1);
});
