-- =====================================================================
-- V28 - Actualiza os DADOS DE TESTE (contas teste.*@ingenium.test)
--   * todas as contas de teste passam a poder entrar: senha  Ingenium@2026
--   * "Sobre mim" e tags suficientes para passarem o rigor das candidaturas
--   * mais 2 estudantes e 1 empresa da saúde
--   * vagas abertas (prazos renovados) + 3 vagas novas
--   * 3 comunidades com membros e publicações
--   * algumas candidaturas e seguidores
-- É seguro mesmo que a base de dados já não tenha as contas da V15
-- (cada bloco só actua se as contas existirem). ASCII de propósito.
--
-- Contas (email / username):
--   teste.redes@ingenium.test        ana_redes        (Redes, procura ESTAGIO)
--   teste.informatica@ingenium.test  bruno_info       (Eng. Informatica, AMBOS)
--   teste.contabilidade@ingenium.test carla_contabil  (Contabilidade, EMPREGO)
--   teste.semcurso@ingenium.test     daniel_semcurso  (perfil incompleto de proposito)
--   teste.web@ingenium.test          eva_web          (Prog. Web, ESTAGIO)        NOVA
--   teste.enfermagem@ingenium.test   filipe_enf       (Enfermagem, EMPREGO)       NOVA
--   teste.tecnomoz@ingenium.test     tecnomoz         (empresa TI)
--   teste.contamais@ingenium.test    contamais        (empresa gestao)
--   teste.saudeviva@ingenium.test    saudeviva        (empresa saude)             NOVA
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Contas novas
-- ---------------------------------------------------------------------
INSERT INTO usuario (id, email, password, user_type, username)
SELECT v.id::uuid, v.email, 'x', v.type, v.username
FROM (VALUES
          ('a0000000-0000-0000-0000-000000000005', 'teste.web@ingenium.test',        'STUDENT', 'eva_web'),
          ('a0000000-0000-0000-0000-000000000006', 'teste.enfermagem@ingenium.test', 'STUDENT', 'filipe_enf'),
          ('c0000000-0000-0000-0000-000000000003', 'teste.saudeviva@ingenium.test',  'COMPANY', 'saudeviva')
     ) AS v(id, email, type, username)
WHERE NOT EXISTS (SELECT 1 FROM usuario u
                  WHERE u.id = v.id::uuid OR u.email = v.email OR u.username = v.username);

INSERT INTO students (id, full_name, course_id, birth_date, seeking)
SELECT v.id::uuid, v.name, v.course::uuid, v.birth::date, v.seeking
FROM (VALUES
          ('a0000000-0000-0000-0000-000000000005', 'Eva Programadora', 'b0781d33-b343-4b6c-93c5-87561895b132', '2004-03-18', 'INTERNSHIP'),
          ('a0000000-0000-0000-0000-000000000006', 'Filipe Enfermeiro', '895f61c0-8d81-4f2c-8e03-b445031480cf', '2001-09-02', 'JOB')
     ) AS v(id, name, course, birth, seeking)
WHERE EXISTS (SELECT 1 FROM usuario u WHERE u.id = v.id::uuid)
  AND NOT EXISTS (SELECT 1 FROM students s WHERE s.id = v.id::uuid);

INSERT INTO company (id, company_name, corporate_name, activity_area_id)
SELECT 'c0000000-0000-0000-0000-000000000003'::uuid, 'SaudeViva', 'SaudeViva Clinicas Lda',
       '936f18b5-4ac1-4481-a8b9-97d3f1042b3f'::uuid
    WHERE EXISTS (SELECT 1 FROM usuario WHERE id = 'c0000000-0000-0000-0000-000000000003')
  AND NOT EXISTS (SELECT 1 FROM company WHERE id = 'c0000000-0000-0000-0000-000000000003');

-- ---------------------------------------------------------------------
-- 2. Todas as contas de teste entram com a senha  Ingenium@2026  (BCrypt)
-- ---------------------------------------------------------------------
UPDATE usuario
SET password = '$2a$10$ZFGB0hgVi9mXV7EbdkfSCusQF2a9lyDT3lxBNp7j8pWstu1Nz8R86'
WHERE email LIKE 'teste.%@ingenium.test';

-- ---------------------------------------------------------------------
-- 3. "Sobre mim" e contactos (o Daniel fica sem nada para testar o rigor)
-- ---------------------------------------------------------------------
UPDATE usuario u
SET bio = v.bio, contact_location = v.loc
    FROM (VALUES
          ('a0000000-0000-0000-0000-000000000001', 'Estudante de Administracao de Redes. Gosto de configurar routers, VLANs e de seguranca informatica.', 'Maputo'),
          ('a0000000-0000-0000-0000-000000000002', 'Estudante de Engenharia Informatica. Desenvolvo apps moveis e web e estou a aprender IA.', 'Matola'),
          ('a0000000-0000-0000-0000-000000000003', 'Finalista de Contabilidade. Domino Excel avancado e fiscalidade mocambicana.', 'Maputo'),
          ('a0000000-0000-0000-0000-000000000005', 'Programadora web em formacao: HTML, CSS, JavaScript e bases de dados.', 'Beira'),
          ('a0000000-0000-0000-0000-000000000006', 'Enfermeiro recem-formado, interessado em saude publica e cuidados clinicos.', 'Nampula'),
          ('c0000000-0000-0000-0000-000000000001', 'TecnoMoz: solucoes de redes e software para empresas mocambicanas.', 'Maputo'),
          ('c0000000-0000-0000-0000-000000000002', 'ContaMais: contabilidade, auditoria e consultoria fiscal.', 'Maputo'),
          ('c0000000-0000-0000-0000-000000000003', 'SaudeViva: rede de clinicas privadas em Mocambique.', 'Nampula')
     ) AS v(id, bio, loc)
WHERE u.id = v.id::uuid;

-- ---------------------------------------------------------------------
-- 4. Tags do perfil (3 ou mais = podem candidatar-se)
-- ---------------------------------------------------------------------
INSERT INTO user_tag (user_id, tag_id)
SELECT v.user_id::uuid, t.id
FROM (VALUES
          ('a0000000-0000-0000-0000-000000000001', 'redes'),
          ('a0000000-0000-0000-0000-000000000001', 'vlan'),
          ('a0000000-0000-0000-0000-000000000001', 'ciberseguranca'),
          ('a0000000-0000-0000-0000-000000000001', 'programacao'),
          ('a0000000-0000-0000-0000-000000000002', 'programacao'),
          ('a0000000-0000-0000-0000-000000000002', 'desenvolvimento-web'),
          ('a0000000-0000-0000-0000-000000000002', 'appmobile'),
          ('a0000000-0000-0000-0000-000000000002', 'bases-de-dados'),
          ('a0000000-0000-0000-0000-000000000002', 'inteligencia-artificial'),
          ('a0000000-0000-0000-0000-000000000003', 'contabilidade'),
          ('a0000000-0000-0000-0000-000000000003', 'excel'),
          ('a0000000-0000-0000-0000-000000000003', 'fiscalidade'),
          ('a0000000-0000-0000-0000-000000000003', 'gestao-financeira'),
          ('a0000000-0000-0000-0000-000000000005', 'desenvolvimento-web'),
          ('a0000000-0000-0000-0000-000000000005', 'programacao'),
          ('a0000000-0000-0000-0000-000000000005', 'bases-de-dados'),
          ('a0000000-0000-0000-0000-000000000006', 'enfermagem-clinica'),
          ('a0000000-0000-0000-0000-000000000006', 'saude-publica'),
          ('a0000000-0000-0000-0000-000000000006', 'farmacologia')
     ) AS v(user_id, slug)
         JOIN tag t ON t.slug = v.slug
         JOIN usuario u ON u.id = v.user_id::uuid
ON CONFLICT DO NOTHING;

-- ---------------------------------------------------------------------
-- 5. Vagas: renova os prazos das abertas e cria 3 novas
-- ---------------------------------------------------------------------
UPDATE job
SET application_start = CURRENT_DATE - 2,
    application_end   = CURRENT_DATE + 45,
    start_date        = CASE WHEN start_date IS NULL THEN NULL ELSE CURRENT_DATE + 60 END,
    end_date          = CASE WHEN end_date   IS NULL THEN NULL ELSE CURRENT_DATE + 180 END
WHERE post_id IN ('f0000000-0000-0000-0000-000000000001', 'f0000000-0000-0000-0000-000000000002',
                  'f0000000-0000-0000-0000-000000000003', 'f0000000-0000-0000-0000-000000000006',
                  'f0000000-0000-0000-0000-000000000007');

INSERT INTO post (id, author_id, post_type, created_at)
SELECT v.id::uuid, v.author::uuid, 'JOB', now() - v.age::interval
FROM (VALUES
          ('f0000000-0000-0000-0000-000000000008', 'c0000000-0000-0000-0000-000000000003', '5 hours'),
          ('f0000000-0000-0000-0000-000000000009', 'c0000000-0000-0000-0000-000000000001', '1 day'),
          ('f0000000-0000-0000-0000-000000000010', 'c0000000-0000-0000-0000-000000000002', '2 days')
     ) AS v(id, author, age)
WHERE EXISTS (SELECT 1 FROM company c WHERE c.id = v.author::uuid)
    ON CONFLICT (id) DO NOTHING;

INSERT INTO job (post_id, company_id, title, description, work_type,
                 application_start, application_end, start_date, end_date, status)
SELECT v.id::uuid, v.company::uuid, v.title, v.descr, v.wt,
       CURRENT_DATE - 1, CURRENT_DATE + 40,
       CASE WHEN v.wt = 'JOB' THEN NULL ELSE CURRENT_DATE + 50 END,
       CASE WHEN v.wt = 'JOB' THEN NULL ELSE CURRENT_DATE + 170 END,
       'OPEN'
FROM (VALUES
          ('f0000000-0000-0000-0000-000000000008', 'c0000000-0000-0000-0000-000000000003',
           'Enfermeiro Estagiario', 'Estagio nas nossas clinicas de Nampula, com acompanhamento de um tutor.', 'INTERNSHIP'),
          ('f0000000-0000-0000-0000-000000000009', 'c0000000-0000-0000-0000-000000000001',
           'Programador Full-stack Junior', 'Desenvolvimento web (frontend e backend) e bases de dados.', 'BOTH'),
          ('f0000000-0000-0000-0000-000000000010', 'c0000000-0000-0000-0000-000000000002',
           'Auditor Junior', 'Apoio em auditorias a PMEs. Excel avancado obrigatorio.', 'JOB')
     ) AS v(id, company, title, descr, wt)
WHERE EXISTS (SELECT 1 FROM post p WHERE p.id = v.id::uuid)
    ON CONFLICT (post_id) DO NOTHING;

INSERT INTO post_tag (post_id, tag_id)
SELECT v.post_id::uuid, t.id
FROM (VALUES
          ('f0000000-0000-0000-0000-000000000008', 'enfermagem-clinica'),
          ('f0000000-0000-0000-0000-000000000008', 'saude-publica'),
          ('f0000000-0000-0000-0000-000000000009', 'desenvolvimento-web'),
          ('f0000000-0000-0000-0000-000000000009', 'programacao'),
          ('f0000000-0000-0000-0000-000000000009', 'bases-de-dados'),
          ('f0000000-0000-0000-0000-000000000010', 'auditoria'),
          ('f0000000-0000-0000-0000-000000000010', 'contabilidade'),
          ('f0000000-0000-0000-0000-000000000010', 'excel')
     ) AS v(post_id, slug)
         JOIN tag t ON t.slug = v.slug
         JOIN post p ON p.id = v.post_id::uuid
ON CONFLICT DO NOTHING;

-- ---------------------------------------------------------------------
-- 6. Comunidades (ids d000...)
-- ---------------------------------------------------------------------
INSERT INTO community (id, name, description, rules, owner_id)
SELECT v.id::uuid, v.name, v.descr, v.rules, v.owner::uuid
FROM (VALUES
          ('d0000000-0000-0000-0000-000000000001', 'Programadores de Mocambique',
           'Partilha de projectos, duvidas e oportunidades em programacao.',
           '1. Respeito sempre. 2. Nada de spam. 3. Partilha codigo com contexto.',
           'a0000000-0000-0000-0000-000000000002'),
          ('d0000000-0000-0000-0000-000000000002', 'Redes e Seguranca',
           'Configuracao de redes, certificacoes e ciberseguranca.',
           'Nao partilhes dados sensiveis nem tecnicas para atacar sistemas de terceiros.',
           'a0000000-0000-0000-0000-000000000001'),
          ('d0000000-0000-0000-0000-000000000003', 'Financas para Estudantes',
           'Contabilidade, Excel e fiscalidade explicados entre colegas.',
           NULL,
           'a0000000-0000-0000-0000-000000000003')
     ) AS v(id, name, descr, rules, owner)
WHERE EXISTS (SELECT 1 FROM usuario u WHERE u.id = v.owner::uuid)
  AND NOT EXISTS (SELECT 1 FROM community c
                  WHERE c.id = v.id::uuid OR (lower(c.name) = lower(v.name) AND c.deleted_at IS NULL));

INSERT INTO community_member (community_id, user_id, role)
SELECT v.cid::uuid, v.uid::uuid, v.role
FROM (VALUES
          ('d0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000002', 'OWNER'),
          ('d0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000005', 'ADMIN'),
          ('d0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000001', 'MEMBER'),
          ('d0000000-0000-0000-0000-000000000001', 'c0000000-0000-0000-0000-000000000001', 'MEMBER'),
          ('d0000000-0000-0000-0000-000000000002', 'a0000000-0000-0000-0000-000000000001', 'OWNER'),
          ('d0000000-0000-0000-0000-000000000002', 'a0000000-0000-0000-0000-000000000002', 'MEMBER'),
          ('d0000000-0000-0000-0000-000000000003', 'a0000000-0000-0000-0000-000000000003', 'OWNER'),
          ('d0000000-0000-0000-0000-000000000003', 'c0000000-0000-0000-0000-000000000002', 'MEMBER')
     ) AS v(cid, uid, role)
         JOIN community c ON c.id = v.cid::uuid
JOIN usuario u ON u.id = v.uid::uuid
    ON CONFLICT DO NOTHING;

INSERT INTO community_tag (community_id, tag_id)
SELECT v.cid::uuid, t.id
FROM (VALUES
          ('d0000000-0000-0000-0000-000000000001', 'programacao'),
          ('d0000000-0000-0000-0000-000000000001', 'desenvolvimento-web'),
          ('d0000000-0000-0000-0000-000000000001', 'appmobile'),
          ('d0000000-0000-0000-0000-000000000002', 'redes'),
          ('d0000000-0000-0000-0000-000000000002', 'ciberseguranca'),
          ('d0000000-0000-0000-0000-000000000003', 'contabilidade'),
          ('d0000000-0000-0000-0000-000000000003', 'excel'),
          ('d0000000-0000-0000-0000-000000000003', 'fiscalidade')
     ) AS v(cid, slug)
         JOIN tag t ON t.slug = v.slug
         JOIN community c ON c.id = v.cid::uuid
ON CONFLICT DO NOTHING;

-- publicações dentro das comunidades (ids f...31-34)
INSERT INTO post (id, author_id, post_type, created_at, community_id)
SELECT v.id::uuid, v.author::uuid, 'GENERAL', now() - v.age::interval, v.cid::uuid
FROM (VALUES
          ('f0000000-0000-0000-0000-000000000031', 'a0000000-0000-0000-0000-000000000002', '3 hours',  'd0000000-0000-0000-0000-000000000001'),
          ('f0000000-0000-0000-0000-000000000032', 'a0000000-0000-0000-0000-000000000005', '1 day',    'd0000000-0000-0000-0000-000000000001'),
          ('f0000000-0000-0000-0000-000000000033', 'a0000000-0000-0000-0000-000000000001', '6 hours',  'd0000000-0000-0000-0000-000000000002'),
          ('f0000000-0000-0000-0000-000000000034', 'a0000000-0000-0000-0000-000000000003', '2 days',   'd0000000-0000-0000-0000-000000000003')
     ) AS v(id, author, age, cid)
WHERE EXISTS (SELECT 1 FROM community_member m
              WHERE m.community_id = v.cid::uuid AND m.user_id = v.author::uuid)
    ON CONFLICT (id) DO NOTHING;

INSERT INTO general_post (post_id, content)
SELECT v.id::uuid, v.content
FROM (VALUES
          ('f0000000-0000-0000-0000-000000000031', 'Bem-vindos! Apresentem-se e digam em que projecto estao a trabalhar.'),
          ('f0000000-0000-0000-0000-000000000032', 'Alguem tem um bom tutorial de React para principiantes?'),
          ('f0000000-0000-0000-0000-000000000033', 'Vou estudar para o CCNA em Janeiro. Quem quer fazer grupo de estudo?'),
          ('f0000000-0000-0000-0000-000000000034', 'Partilho um modelo de Excel para calcular o IRPS. Comentem melhorias!')
     ) AS v(id, content)
WHERE EXISTS (SELECT 1 FROM post p WHERE p.id = v.id::uuid)
    ON CONFLICT (post_id) DO NOTHING;

-- ---------------------------------------------------------------------
-- 7. Seguidores novos e algumas candidaturas
-- ---------------------------------------------------------------------
INSERT INTO follower (follower_id, followed_id)
SELECT v.a::uuid, v.b::uuid
FROM (VALUES
          ('a0000000-0000-0000-0000-000000000005', 'a0000000-0000-0000-0000-000000000002'),
          ('a0000000-0000-0000-0000-000000000002', 'a0000000-0000-0000-0000-000000000005'),
          ('a0000000-0000-0000-0000-000000000005', 'c0000000-0000-0000-0000-000000000001'),
          ('a0000000-0000-0000-0000-000000000006', 'c0000000-0000-0000-0000-000000000003'),
          ('a0000000-0000-0000-0000-000000000003', 'a0000000-0000-0000-0000-000000000002')
     ) AS v(a, b)
         JOIN usuario ua ON ua.id = v.a::uuid
JOIN usuario ub ON ub.id = v.b::uuid
    ON CONFLICT DO NOTHING;

INSERT INTO application (job_post_id, student_id, message, status)
SELECT v.job::uuid, v.student::uuid, v.msg, v.status
FROM (VALUES
          ('f0000000-0000-0000-0000-000000000001', 'a0000000-0000-0000-0000-000000000001',
           'Tenho experiencia com VLANs no Packet Tracer e gostava muito de aplicar esse conhecimento na vossa equipa de infraestrutura.',
           'SHORTLISTED'),
          ('f0000000-0000-0000-0000-000000000002', 'a0000000-0000-0000-0000-000000000002',
           'Desenvolvi uma app de horarios de machimbombos e procuro a minha primeira experiencia profissional em desenvolvimento mobile.',
           'SUBMITTED')
     ) AS v(job, student, msg, status)
         JOIN job j ON j.post_id = v.job::uuid
JOIN students s ON s.id = v.student::uuid
    ON CONFLICT (job_post_id, student_id) DO NOTHING;