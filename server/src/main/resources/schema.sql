CREATE TABLE IF NOT EXISTS rm_hero (
 id VARCHAR(48) PRIMARY KEY, seq_no INT NOT NULL UNIQUE,
 lane_codes VARCHAR(12) NOT NULL, hero_name VARCHAR(80) NOT NULL,
 title VARCHAR(100) NOT NULL, aliases_json TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS rm_guide (
 hero_id VARCHAR(48) PRIMARY KEY, tips_json TEXT NOT NULL,
 FOREIGN KEY (hero_id) REFERENCES rm_hero(id)
);
CREATE TABLE IF NOT EXISTS rm_build (
 hero_id VARCHAR(48) PRIMARY KEY, levels_json TEXT NOT NULL, items_json TEXT NOT NULL,
 rune VARCHAR(80) NOT NULL, secondary_rune VARCHAR(80) NOT NULL,
 gear_note TEXT NOT NULL, rune_note TEXT NOT NULL,
 FOREIGN KEY (hero_id) REFERENCES rm_hero(id)
);
CREATE TABLE IF NOT EXISTS rm_advice (
 hero_id VARCHAR(48) NOT NULL, kind VARCHAR(4) NOT NULL, seq_no INT NOT NULL,
 opponent VARCHAR(48) NOT NULL, reason_text TEXT NOT NULL, response_text TEXT NOT NULL,
 PRIMARY KEY(hero_id,kind,seq_no), UNIQUE(hero_id,kind,opponent),
 CHECK(kind IN ('ban','pick')),
 FOREIGN KEY (hero_id) REFERENCES rm_hero(id),
 FOREIGN KEY (opponent) REFERENCES rm_hero(id)
);
CREATE TABLE IF NOT EXISTS rm_matchup (
 ally VARCHAR(48) NOT NULL, enemy VARCHAR(48) NOT NULL, seq_no INT NOT NULL UNIQUE,
 title VARCHAR(255) NOT NULL, steps_json TEXT NOT NULL, PRIMARY KEY(ally,enemy),
 FOREIGN KEY (ally) REFERENCES rm_hero(id), FOREIGN KEY (enemy) REFERENCES rm_hero(id)
);
CREATE TABLE IF NOT EXISTS rm_label (
 label_id VARCHAR(24) PRIMARY KEY, label_name VARCHAR(100) NOT NULL
);
CREATE TABLE IF NOT EXISTS rm_migration (
 migration_id VARCHAR(64) PRIMARY KEY
);
