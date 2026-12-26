PRAGMA foreign_keys = ON;
CREATE TABLE IF NOT EXISTS devices (
  id TEXT PRIMARY KEY, first_seen INTEGER NOT NULL, trial_until INTEGER NOT NULL,
  activated_at INTEGER, activation_source TEXT CHECK(activation_source IN ('qpay','serial')),
  last_seen INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS invoices (
  id TEXT PRIMARY KEY, device_id TEXT NOT NULL UNIQUE REFERENCES devices(id),
  amount INTEGER NOT NULL CHECK(amount=88000), currency TEXT NOT NULL CHECK(currency='MNT'),
  callback_token TEXT NOT NULL UNIQUE, qpay_id TEXT UNIQUE, qr_image TEXT,
  state TEXT NOT NULL CHECK(state IN ('creating','pending','paid','review')),
  created_at INTEGER NOT NULL, paid_at INTEGER
);
CREATE TABLE IF NOT EXISTS payments (
  qpay_payment_id TEXT PRIMARY KEY,
  invoice_id TEXT NOT NULL UNIQUE REFERENCES invoices(id), amount INTEGER NOT NULL CHECK(amount=88000),
  verified_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS serials (
  key_hash TEXT PRIMARY KEY, device_id TEXT NOT NULL REFERENCES devices(id),
  created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL, redeemed_at INTEGER,
  note TEXT NOT NULL DEFAULT ''
);
CREATE INDEX IF NOT EXISTS serials_device ON serials(device_id);
CREATE TABLE IF NOT EXISTS limits (
  bucket TEXT PRIMARY KEY, count INTEGER NOT NULL, expires_at INTEGER NOT NULL
);
