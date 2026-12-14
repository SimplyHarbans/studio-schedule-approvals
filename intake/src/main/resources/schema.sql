-- Additive v1 schema. Reopening a database never resets cases or reservations.
CREATE TABLE IF NOT EXISTS desk_workspace (
  owner_key VARCHAR(190) PRIMARY KEY
);
CREATE TABLE IF NOT EXISTS desk_case (
  id VARCHAR(36) PRIMARY KEY,
  owner_key VARCHAR(190) NOT NULL REFERENCES desk_workspace(owner_key),
  request_key VARCHAR(36) NOT NULL,
  request_hash VARCHAR(64) NOT NULL,
  revision BIGINT NOT NULL CHECK (revision >= 1),
  updated_at VARCHAR(40) NOT NULL,
  state_json CLOB NOT NULL,
  UNIQUE (owner_key, request_key)
);
CREATE INDEX IF NOT EXISTS desk_case_owner ON desk_case(owner_key, updated_at);
CREATE TABLE IF NOT EXISTS desk_reservation (
  id VARCHAR(40) PRIMARY KEY,
  owner_key VARCHAR(190) NOT NULL REFERENCES desk_workspace(owner_key),
  case_id VARCHAR(36),
  operation_key VARCHAR(36) NOT NULL,
  quote_id VARCHAR(36),
  room_id VARCHAR(20) NOT NULL,
  rehearsal_date VARCHAR(10) NOT NULL,
  starts_at INT NOT NULL,
  ends_at INT NOT NULL,
  amount_ore BIGINT NOT NULL CHECK (amount_ore >= 0),
  created_at VARCHAR(40) NOT NULL,
  CHECK (ends_at > starts_at),
  UNIQUE (owner_key, operation_key),
  UNIQUE (owner_key, case_id)
);
CREATE INDEX IF NOT EXISTS desk_reservation_slot ON desk_reservation(owner_key, room_id, rehearsal_date, starts_at, ends_at);
