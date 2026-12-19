interface Statement {
  bind(...values: (string | number)[]): Statement;
  first<T>(): Promise<T | null>;
  run(): Promise<{success: boolean}>;
}
export interface AccountDb { prepare(sql: string): Statement }

function randomHex(size: number): string {
  return Array.from(crypto.getRandomValues(new Uint8Array(size)), b => b.toString(16).padStart(2,"0")).join("");
}

async function digest(token: string): Promise<string> {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token));
  return Array.from(new Uint8Array(bytes), b => b.toString(16).padStart(2,"0")).join("");
}

// Call only from a rate-limited registration endpoint.
export async function register(db: AccountDb): Promise<{accountId:string;token:string}> {
  const accountId = randomHex(16);
  const token = randomHex(32);
  const result = await db.prepare("INSERT INTO reserve_accounts(account_id, credential_hash) VALUES (?, ?)").bind(accountId, await digest(token)).run();
  if (!result.success) throw Error("registration failed");
  return {accountId, token};
}

export async function authenticate(db: AccountDb, request: Request): Promise<string | null> {
  const match = /^Bearer ([a-f0-9]{64})$/.exec(request.headers.get("Authorization") ?? "");
  if (!match) return null;
  const row = await db.prepare("SELECT account_id FROM reserve_accounts WHERE credential_hash = ?").bind(await digest(match[1])).first<{account_id:string}>();
  return row?.account_id ?? null;
}
