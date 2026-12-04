-- Annonces de troc (US1, US2, US5). Schéma géré uniquement par Flyway (Hibernate : ddl-auto=validate).
CREATE TABLE annonce (
    id             UUID          PRIMARY KEY,
    titre          VARCHAR(100)  NOT NULL CHECK (char_length(titre) >= 3),
    description    VARCHAR(2000) NOT NULL,
    categorie      VARCHAR(20)   NOT NULL
                   CHECK (categorie IN ('FIGURINE', 'BD', 'BLURAY_DVD', 'JEU_DE_SOCIETE', 'LIVRE', 'AFFICHE', 'AUTRE')),
    type_annonce   VARCHAR(10)   NOT NULL CHECK (type_annonce IN ('ECHANGE', 'DON')),
    statut         VARCHAR(10)   NOT NULL CHECK (statut IN ('PUBLIEE', 'MASQUEE')),
    auteur_id      VARCHAR(64)   NOT NULL,   -- "sub" Keycloak, jamais exposé par l'API
    auteur_pseudo  VARCHAR(100)  NOT NULL,
    publiee_le     TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    masquee_le     TIMESTAMP(6) WITH TIME ZONE,
    motif_masquage VARCHAR(500)
);

-- US2 : liste des annonces publiées, la plus récente d'abord, avec ou sans filtre de catégorie
CREATE INDEX idx_annonce_statut_date           ON annonce (statut, publiee_le DESC);
CREATE INDEX idx_annonce_statut_categorie_date ON annonce (statut, categorie, publiee_le DESC);
