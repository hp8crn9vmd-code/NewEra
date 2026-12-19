import { verifySsv } from "./ssv";

interface Statement {
  bind(...values: (string | number)[]): Statement;
  first<T>(): Promise<T | null>;
  run(): Promise<{success: boolean}>;
}
interface Env {
  DB: {prepare(sql: string): Statement};
  ENABLE_SSV?: string;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname !== "/ssv" || request.method !== "GET") return new Response("Not found", {status:404});
    if (env.ENABLE_SSV !== "true") return new Response("Disabled", {status:503});
    let p: URLSearchParams;
    try {
      p = await verifySsv(url.search.slice(1));
    } catch {
      // A transient key-fetch failure must not acknowledge a reward.
      return new Response("Verification failed", {status:503});
    }
    const tx = p.get("transaction_id") ?? "";
    const id = p.get("custom_data") ?? "";
    const timestamp = p.get("timestamp") ?? "";
    const now = Math.floor(Date.now()/1000);
    if (p.get("ad_unit") !== "7531375076" ||
        p.get("reward_amount") !== "12" || p.get("reward_item") !== "Access Hours" ||
        !/^[A-Za-z0-9_-]{1,128}$/.test(tx) ||
        !/^[A-Za-z0-9_-]{32,128}$/.test(id) ||
        !/^[0-9]{13}$/.test(timestamp)) return new Response("Invalid reward", {status:400});
    const event = Math.floor(Number(timestamp)/1000);
    if (event > now + 60 || event < now - 86400) return new Response("Invalid timestamp", {status:400});
    try {
      const existing = await env.DB.prepare("SELECT request_id FROM verified_rewards WHERE transaction_id = ?").bind(tx).first<{request_id:string}>();
      if (existing) return new Response(existing.request_id === id ? "OK" : "Conflict", {status:existing.request_id === id ? 200 : 409});
      const recharge = await env.DB.prepare("SELECT created_at, valid_until FROM recharge_requests WHERE request_id = ?").bind(id).first<{created_at:number;valid_until:number}>();
      if (!recharge || event < recharge.created_at || event > recharge.valid_until) return new Response("Invalid request", {status:400});
      try {
        const result = await env.DB.prepare("INSERT INTO verified_rewards(transaction_id, request_id, received_at, reward_seconds) VALUES (?, ?, ?, 43200)").bind(tx,id,now).run();
        if (!result.success) throw Error("insert failed");
      } catch {
        const duplicate = await env.DB.prepare("SELECT request_id FROM verified_rewards WHERE transaction_id = ?").bind(tx).first<{request_id:string}>();
        if (duplicate?.request_id !== id) return new Response("Reward not committed", {status:503});
      }
      return new Response("OK");
    } catch {
      return new Response("Storage unavailable", {status:503});
    }
  }
};
