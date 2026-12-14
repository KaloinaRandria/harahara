-- Exécuté une seule fois, à la création du volume de données.
-- pgcrypto sert à hacher le mot de passe du premier ADMIN (deploy/sql/02_creer_admin.sql).
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- Comme en production : seul le propriétaire se connecte à la base.
REVOKE CONNECT ON DATABASE "HARAHARA_PREPROD" FROM PUBLIC;
