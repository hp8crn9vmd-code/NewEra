// Internal primitive only. Call after authenticating the account and reading
// its committed expiry from the ledger. Never accept client-supplied expiry.
function base64url(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g,"-").replace(/\//g,"_").replace(/=+$/,"");
}

export async function signEntitlement(accountId: string, expiresAt: number, now: number,
  keyId: string, privateKey: CryptoKey): Promise<string> {
  if (!/^[A-Za-z0-9_-]{16,128}$/.test(accountId) ||
      !/^[A-Za-z0-9_-]{1,64}$/.test(keyId) ||
      !Number.isSafeInteger(now) || now < 0 ||
      !Number.isSafeInteger(expiresAt) || expiresAt < 0 ||
      expiresAt > now + 216000) throw Error("Invalid entitlement");
  const payload = base64url(new TextEncoder().encode(JSON.stringify({
    v: 1, aud: "newera-drive-reserve", sub: accountId,
    iat: now, exp: Math.max(now, expiresAt), kid: keyId
  })));
  const signature = await crypto.subtle.sign(
    {name:"ECDSA", hash:"SHA-256"}, privateKey, new TextEncoder().encode(payload)
  );
  return payload + "." + base64url(new Uint8Array(signature));
}
