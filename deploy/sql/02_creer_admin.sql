-- =====================================================================
-- Creation du premier compte ADMIN de production.
-- A executer APRES le premier demarrage de l'application (Flyway doit
-- avoir cree les tables utilisateur / role / utilisateur_role) :
--
--   docker compose -f docker-compose.preprod.yml exec -T db \
--     psql -U harahara -d HARAHARA_PREPROD \
--     -v mdp="Provisoire2026!" -v email="admin@entreprise.mg" \
--     < deploy/sql/02_creer_admin.sql
--
-- Le mot de passe est PROVISOIRE : doit_changer_mot_de_passe = TRUE force
-- son changement a la premiere connexion. Les autres comptes sont ensuite
-- crees par l'ADMIN depuis l'ecran Utilisateurs.
-- Sans effet si le compte "admin" existe deja.
-- =====================================================================

\set ON_ERROR_STOP on

BEGIN;

INSERT INTO utilisateur (username, password, nom_complet, email, actif, doit_changer_mot_de_passe, date_mot_de_passe)
VALUES ('admin',
        -- Hachage BCrypt (format $2a$ reconnu par Spring Security), prefixe {bcrypt}
        '{bcrypt}' || crypt(:'mdp', gen_salt('bf', 10)),
        'Administrateur',
        :'email',
        TRUE,
        TRUE,
        now())
ON CONFLICT (username) DO NOTHING;

INSERT INTO utilisateur_role (utilisateur_id, role_id)
SELECT u.id, r.id
FROM utilisateur u
JOIN role r ON r.code = 'ADMIN'
WHERE u.username = 'admin'
ON CONFLICT DO NOTHING;

COMMIT;

SELECT u.username, u.actif, u.doit_changer_mot_de_passe, r.code AS role
FROM utilisateur u
JOIN utilisateur_role ur ON ur.utilisateur_id = u.id
JOIN role r ON r.id = ur.role_id
WHERE u.username = 'admin';
