// Google SSV signs the original encoded query preceding &signature=.
const KEYS_URL = "https://www.gstatic.com/admob/reward/verifier-keys.json";

function decode64(value: string) {
  const s = value.replace(/-/g, "+").replace(/_/g, "/");
  return Uint8Array.from(atob(s.padEnd(Math.ceil(s.length / 4) * 4, "=")), c => c.charCodeAt(0));
}

// Google returns ASN.1 DER ECDSA signatures; Web Crypto expects raw r || s.
export function derToRaw(bytes: Uint8Array) {
  if (bytes.length < 8 || bytes[0] !== 0x30 || bytes[1] !== bytes.length - 2) throw Error("DER sequence");
  let pos = 2;
  const out = new Uint8Array(64);
  for (let i = 0; i < 2; i++) {
    if (bytes[pos++] !== 2) throw Error("DER integer");
    const len = bytes[pos++];
    if (!len || len > 33 || pos + len > bytes.length) throw Error("DER length");
    let v = bytes.slice(pos, pos + len);
    pos += len;
    if (v[0] & 128) throw Error("negative integer");
    if (v.length > 1 && v[0] === 0) {
      if (!(v[1] & 128)) throw Error("noncanonical integer");
      v = v.slice(1);
    }
    if (v.length > 32) throw Error("integer overflow");
    out.set(v, i * 32 + 32 - v.length);
  }
  if (pos !== bytes.length) throw Error("trailing DER");
  return out;
}

export async function verifySsv(rawQuery: string): Promise<URLSearchParams> {
  if (rawQuery.length > 8192) throw Error("query too long");
  const match = /^(.+)&signature=([^&]+)&key_id=([0-9]+)$/.exec(rawQuery);
  if (!match) throw Error("invalid signature fields");
  const params = new URLSearchParams(match[1]);
  const seen = new Set<string>();
  for (const [name] of params) {
    if (seen.has(name) || name === "signature" || name === "key_id") throw Error("duplicate field");
    seen.add(name);
  }
  // Workers reject redirect: "error", so a redirect is refused by its status instead.
  const response = await fetch(KEYS_URL, { redirect: "manual", signal: AbortSignal.timeout(5000) });
  if (response.status !== 200) throw Error("verifier keys unavailable");
  const body = await response.json() as {keys: {keyId: number; pem: string}[]};
  const entry = body.keys.find(k => String(k.keyId) === match[3]);
  if (!entry) throw Error("unknown key");
  const spki = decode64(entry.pem.replace(/-----BEGIN PUBLIC KEY-----|-----END PUBLIC KEY-----|\s/g, ""));
  const key = await crypto.subtle.importKey("spki", spki, {name:"ECDSA", namedCurve:"P-256"}, false, ["verify"]);
  const signature = derToRaw(decode64(decodeURIComponent(match[2])));
  if (!await crypto.subtle.verify({name:"ECDSA", hash:"SHA-256"}, key, signature, new TextEncoder().encode(match[1]))) {
    throw Error("invalid signature");
  }
  return params;
}
