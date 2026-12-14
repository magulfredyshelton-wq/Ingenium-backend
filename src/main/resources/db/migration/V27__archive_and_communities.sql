-- 1) Arquivar publicações: some do feed e do perfil público, mas o autor continua a vê-la
ALTER TABLE post ADD COLUMN archived_at timestamptz NULL;

CREATE INDEX idx_post_author_archived
    ON post (author_id, archived_at DESC)
    WHERE deleted_at IS NULL AND archived_at IS NOT NULL;

-- 2) Comunidades
CREATE TABLE community (
                           id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
                           name         varchar(80)   NOT NULL,
                           description  varchar(1000) NULL,
                           rules        varchar(2000) NULL,
                           owner_id     uuid          NOT NULL REFERENCES usuario(id),
                           created_at   timestamptz   NOT NULL DEFAULT now(),
                           updated_at   timestamptz   NOT NULL DEFAULT now(),
                           deleted_at   timestamptz   NULL,
                           CHECK (char_length(trim(name)) >= 3)
);

-- o nome é único (sem distinguir maiúsculas) entre as comunidades que existem
CREATE UNIQUE INDEX uq_community_name
    ON community (lower(name)) WHERE deleted_at IS NULL;

CREATE TABLE community_member (
                                  community_id uuid        NOT NULL REFERENCES community(id) ON DELETE CASCADE,
                                  user_id      uuid        NOT NULL REFERENCES usuario(id) ON DELETE CASCADE,
                                  role         varchar(10) NOT NULL DEFAULT 'MEMBER'
                                      CHECK (role IN ('OWNER', 'ADMIN', 'MEMBER')),
                                  joined_at    timestamptz NOT NULL DEFAULT now(),
                                  PRIMARY KEY (community_id, user_id)
);

CREATE INDEX idx_community_member_user ON community_member (user_id);

-- só um dono por comunidade
CREATE UNIQUE INDEX uq_community_owner
    ON community_member (community_id) WHERE role = 'OWNER';

CREATE TABLE community_tag (
                               community_id uuid NOT NULL REFERENCES community(id) ON DELETE CASCADE,
                               tag_id       uuid NOT NULL REFERENCES tag(id),
                               PRIMARY KEY (community_id, tag_id)
);

-- publicação dentro de uma comunidade (NULL = publicação normal)
ALTER TABLE post ADD COLUMN community_id uuid NULL REFERENCES community(id);

CREATE INDEX idx_post_community
    ON post (community_id, created_at DESC)
    WHERE deleted_at IS NULL AND community_id IS NOT NULL;