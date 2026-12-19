import type { AccountDb } from "./account";

export async function createRecharge(db: AccountDb, accountId: string, now: number): Promise<string | null> {
  const id = Array.from(crypto.getRandomValues(new Uint8Array(32)), b => b.toString(16).padStart(2,"0")).join("");
  // A single SQL statement serializes competing requests and checks capacity.
  const row = await db.prepare(`
    INSERT INTO recharge_requests(request_id, account_id, created_at, valid_until)
    SELECT ?, account_id, ?, ? FROM reserve_accounts a
    WHERE a.account_id = ?
      AND MAX(0, a.expires_at - ?) <= 172800
      AND NOT EXISTS (
        SELECT 1 FROM recharge_requests r
        WHERE r.account_id = a.account_id AND r.valid_until >= ?
          AND NOT EXISTS (SELECT 1 FROM verified_rewards v WHERE v.request_id = r.request_id)
      )
    RETURNING request_id
  `).bind(id, now, now + 900, accountId, now, now).first<{request_id:string}>();
  return row?.request_id ?? null;
}

export async function readExpiry(db: AccountDb, accountId: string): Promise<number> {
  const row = await db.prepare("SELECT expires_at FROM reserve_accounts WHERE account_id = ?")
    .bind(accountId).first<{expires_at:number}>();
  if (!row) throw Error("Unknown account");
  return row.expires_at;
}
