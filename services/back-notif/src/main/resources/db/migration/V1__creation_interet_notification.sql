-- Centres d'intérêt (US3) et notifications (US4). Schéma géré uniquement par Flyway
-- (Hibernate : ddl-auto=validate). membre_id = "sub" Keycloak, jamais exposé par l'API.

CREATE TABLE interet (
    id         UUID        PRIMARY KEY,
    membre_id  VARCHAR(64) NOT NULL,
    categorie  VARCHAR(20) NOT NULL
               CHECK (categorie IN ('FIGURINE', 'BD', 'BLURAY_DVD', 'JEU_DE_SOCIETE', 'LIVRE', 'AFFICHE', 'AUTRE')),
    CONSTRAINT uk_interet_membre_categorie UNIQUE (membre_id, categorie)
);
-- US4 : « qui s'intéresse à cette catégorie ? » (l'unicité couvre déjà la recherche par membre)
CREATE INDEX idx_interet_categorie ON interet (categorie);

CREATE TABLE notification (
    id           UUID          PRIMARY KEY,
    membre_id    VARCHAR(64)   NOT NULL,
    annonce_id   UUID          NOT NULL,
    titre        VARCHAR(100)  NOT NULL,
    categorie    VARCHAR(20)   NOT NULL
                 CHECK (categorie IN ('FIGURINE', 'BD', 'BLURAY_DVD', 'JEU_DE_SOCIETE', 'LIVRE', 'AFFICHE', 'AUTRE')),
    type_annonce VARCHAR(10)   NOT NULL CHECK (type_annonce IN ('ECHANGE', 'DON')),
    creee_le     TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    lue_le       TIMESTAMP(6) WITH TIME ZONE,
    -- idempotence : un événement rejoué ne crée pas de doublon
    CONSTRAINT uk_notification_membre_annonce UNIQUE (membre_id, annonce_id)
);
-- GET /api/notifications : mes notifications, les plus récentes d'abord
CREATE INDEX idx_notification_membre_date ON notification (membre_id, creee_le DESC);
