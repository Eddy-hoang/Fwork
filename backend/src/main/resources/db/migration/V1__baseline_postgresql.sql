-- Baseline captured from PostgreSQL 15 with the pre-remediation JPA mappings.

CREATE TABLE public.audit_logs (
    id uuid NOT NULL,
    action character varying(64) NOT NULL,
    created_at timestamp(6) without time zone NOT NULL,
    detail character varying(1024),
    ip_address character varying(64),
    resource_id uuid,
    resource_type character varying(64),
    user_id uuid,
    username character varying(255)
);

CREATE TABLE public.board_members (
    id uuid NOT NULL,
    role character varying(255) NOT NULL,
    board_id uuid NOT NULL,
    user_id uuid NOT NULL,
    CONSTRAINT board_members_role_check CHECK (((role)::text = ANY ((ARRAY['USER'::character varying, 'ADMIN'::character varying, 'MANAGER'::character varying])::text[])))
);

CREATE TABLE public.boards (
    id uuid NOT NULL,
    color character varying(255),
    created_at timestamp(6) without time zone NOT NULL,
    description character varying(255),
    is_archived boolean NOT NULL,
    "position" integer NOT NULL,
    title character varying(255) NOT NULL,
    updated_at timestamp(6) without time zone,
    created_by uuid NOT NULL,
    updated_by uuid NOT NULL,
    workspace_id uuid NOT NULL
);

CREATE TABLE public.columns (
    id uuid NOT NULL,
    created_at timestamp(6) without time zone NOT NULL,
    name character varying(255) NOT NULL,
    "position" integer NOT NULL,
    updated_at timestamp(6) without time zone,
    board_id uuid NOT NULL,
    CONSTRAINT columns_position_check CHECK (("position" >= 0))
);

CREATE TABLE public.comments (
    id uuid NOT NULL,
    content text NOT NULL,
    created_at timestamp(6) without time zone NOT NULL,
    updated_at timestamp(6) without time zone,
    created_by uuid NOT NULL,
    task_id uuid NOT NULL
);

CREATE TABLE public.labels (
    id uuid NOT NULL,
    color character varying(7) NOT NULL,
    created_at timestamp(6) without time zone NOT NULL,
    name character varying(50) NOT NULL,
    updated_at timestamp(6) without time zone,
    board_id uuid NOT NULL
);

CREATE TABLE public.notifications (
    id uuid NOT NULL,
    created_at timestamp(6) without time zone NOT NULL,
    is_read boolean NOT NULL,
    message text NOT NULL,
    reference_id uuid,
    reference_type character varying(255),
    title character varying(255) NOT NULL,
    type character varying(255) NOT NULL,
    actor_id uuid,
    recipient_id uuid NOT NULL,
    CONSTRAINT notifications_type_check CHECK (((type)::text = ANY ((ARRAY['TASK_ASSIGNED'::character varying, 'TASK_UNASSIGNED'::character varying, 'COMMENT_ADDED'::character varying, 'WORKSPACE_INVITATION'::character varying])::text[])))
);

CREATE TABLE public.refresh_tokens (
    id uuid NOT NULL,
    expiry_date timestamp(6) with time zone NOT NULL,
    family_id uuid,
    replaced_by character varying(255),
    revoked boolean NOT NULL,
    token character varying(255) NOT NULL,
    user_id uuid NOT NULL
);

CREATE TABLE public.task_activities (
    id uuid NOT NULL,
    action_type character varying(50) NOT NULL,
    board_id uuid NOT NULL,
    created_at timestamp(6) without time zone NOT NULL,
    description text,
    metadata jsonb,
    target_id uuid NOT NULL,
    target_type character varying(50) NOT NULL,
    actor_id uuid NOT NULL
);

CREATE TABLE public.task_labels (
    task_id uuid NOT NULL,
    label_id uuid NOT NULL
);

CREATE TABLE public.tasks (
    id uuid NOT NULL,
    created_at timestamp(6) without time zone,
    description text,
    due_date timestamp(6) without time zone,
    is_archived boolean NOT NULL,
    is_completed boolean,
    "position" integer NOT NULL,
    priority character varying(255) NOT NULL,
    title character varying(255) NOT NULL,
    updated_at timestamp(6) without time zone,
    assignee_id uuid,
    column_id uuid NOT NULL,
    created_by uuid NOT NULL,
    updated_by uuid NOT NULL,
    CONSTRAINT tasks_position_check CHECK (("position" >= 0)),
    CONSTRAINT tasks_priority_check CHECK (((priority)::text = ANY ((ARRAY['LOW'::character varying, 'MEDIUM'::character varying, 'HIGH'::character varying, 'URGENT'::character varying])::text[])))
);

CREATE TABLE public.users (
    id uuid NOT NULL,
    avatar text,
    created_at timestamp(6) without time zone NOT NULL,
    email character varying(255) NOT NULL,
    google_sub character varying(255),
    name character varying(100) NOT NULL,
    password_hash character varying(255) NOT NULL,
    role character varying(255) NOT NULL,
    updated_at timestamp(6) without time zone,
    CONSTRAINT users_role_check CHECK (((role)::text = ANY ((ARRAY['USER'::character varying, 'ADMIN'::character varying, 'MANAGER'::character varying])::text[])))
);

CREATE TABLE public.workspace_invitations (
    id uuid NOT NULL,
    created_at timestamp(6) without time zone NOT NULL,
    email character varying(255) NOT NULL,
    expires_at timestamp(6) without time zone NOT NULL,
    role character varying(255) NOT NULL,
    status character varying(255) NOT NULL,
    token_hash character varying(64) NOT NULL,
    invited_by uuid NOT NULL,
    workspace_id uuid NOT NULL,
    CONSTRAINT workspace_invitations_role_check CHECK (((role)::text = ANY ((ARRAY['OWNER'::character varying, 'ADMIN'::character varying, 'MEMBER'::character varying])::text[]))),
    CONSTRAINT workspace_invitations_status_check CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'ACCEPTED'::character varying, 'EXPIRED'::character varying, 'CANCELLED'::character varying])::text[])))
);

CREATE TABLE public.workspace_members (
    id uuid NOT NULL,
    joined_at timestamp(6) without time zone NOT NULL,
    role character varying(255) NOT NULL,
    user_id uuid NOT NULL,
    workspace_id uuid NOT NULL,
    CONSTRAINT workspace_members_role_check CHECK (((role)::text = ANY ((ARRAY['OWNER'::character varying, 'ADMIN'::character varying, 'MEMBER'::character varying])::text[])))
);

CREATE TABLE public.workspaces (
    id uuid NOT NULL,
    created_at timestamp(6) without time zone NOT NULL,
    description character varying(500),
    is_archived boolean NOT NULL,
    name character varying(100) NOT NULL,
    slug character varying(150) NOT NULL,
    updated_at timestamp(6) without time zone,
    created_by uuid NOT NULL,
    updated_by uuid NOT NULL
);

ALTER TABLE ONLY public.audit_logs
    ADD CONSTRAINT audit_logs_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.board_members
    ADD CONSTRAINT board_members_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.boards
    ADD CONSTRAINT boards_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.columns
    ADD CONSTRAINT columns_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.comments
    ADD CONSTRAINT comments_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.labels
    ADD CONSTRAINT labels_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.notifications
    ADD CONSTRAINT notifications_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.refresh_tokens
    ADD CONSTRAINT refresh_tokens_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.task_activities
    ADD CONSTRAINT task_activities_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.task_labels
    ADD CONSTRAINT task_labels_pkey PRIMARY KEY (task_id, label_id);

ALTER TABLE ONLY public.tasks
    ADD CONSTRAINT tasks_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.workspaces
    ADD CONSTRAINT uk5n2kj8tecruebslxu9fm3k3t3 UNIQUE (slug);

ALTER TABLE ONLY public.users
    ADD CONSTRAINT uk6dotkott2kjsp8vw4d0m25fb7 UNIQUE (email);

ALTER TABLE ONLY public.workspace_members
    ADD CONSTRAINT uk6se2rw5firt04m4vpmqvbnr4u UNIQUE (workspace_id, user_id);

ALTER TABLE ONLY public.labels
    ADD CONSTRAINT uk7dmu6fqo8oylf2xw1wlc5dyuf UNIQUE (board_id, name);

ALTER TABLE ONLY public.users
    ADD CONSTRAINT ukfla1a4b51hmn2n4kuw14u210i UNIQUE (google_sub);

ALTER TABLE ONLY public.refresh_tokens
    ADD CONSTRAINT ukghpmfn23vmxfu3spu3lfg4r2d UNIQUE (token);

ALTER TABLE ONLY public.workspace_invitations
    ADD CONSTRAINT ukj0c4nlv7xwcou3k6aafsw41xj UNIQUE (token_hash);

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.workspace_invitations
    ADD CONSTRAINT workspace_invitations_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.workspace_members
    ADD CONSTRAINT workspace_members_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.workspaces
    ADD CONSTRAINT workspaces_pkey PRIMARY KEY (id);

CREATE INDEX idx_audit_logs_action ON public.audit_logs USING btree (action);

CREATE INDEX idx_audit_logs_created_at ON public.audit_logs USING btree (created_at);

CREATE INDEX idx_audit_logs_user_id ON public.audit_logs USING btree (user_id);

CREATE INDEX idx_boards_workspace_id ON public.boards USING btree (workspace_id);

CREATE INDEX idx_columns_board_id ON public.columns USING btree (board_id);

CREATE INDEX idx_comments_task_id ON public.comments USING btree (task_id);

CREATE INDEX idx_invitations_token_hash ON public.workspace_invitations USING btree (token_hash);

CREATE INDEX idx_invitations_workspace_email ON public.workspace_invitations USING btree (workspace_id, email);

CREATE INDEX idx_notifications_query ON public.notifications USING btree (recipient_id, is_read, created_at DESC);

CREATE INDEX idx_task_activities_board_created ON public.task_activities USING btree (board_id, created_at DESC);

CREATE INDEX idx_task_labels_label_id ON public.task_labels USING btree (label_id);

CREATE INDEX idx_task_labels_task_id ON public.task_labels USING btree (task_id);

CREATE INDEX idx_tasks_assignee_id ON public.tasks USING btree (assignee_id);

CREATE INDEX idx_tasks_column_id ON public.tasks USING btree (column_id);

CREATE INDEX idx_tasks_due_date ON public.tasks USING btree (due_date);

CREATE INDEX idx_workspace_members_user_id ON public.workspace_members USING btree (user_id);

ALTER TABLE ONLY public.refresh_tokens
    ADD CONSTRAINT fk1lih5y2npsf8u5o3vhdb9y0os FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.labels
    ADD CONSTRAINT fk2cqcyvlx9wc7pn9vr6n6uqops FOREIGN KEY (board_id) REFERENCES public.boards(id);

ALTER TABLE ONLY public.boards
    ADD CONSTRAINT fk31d80u2mvtudqa9exvbcn8178 FOREIGN KEY (updated_by) REFERENCES public.users(id);

ALTER TABLE ONLY public.comments
    ADD CONSTRAINT fk44lfn5qjtv4kjiuvwnq6nl0e7 FOREIGN KEY (created_by) REFERENCES public.users(id);

ALTER TABLE ONLY public.notifications
    ADD CONSTRAINT fk4sd9fik0uthbk6d9rsxco4uja FOREIGN KEY (actor_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.workspace_members
    ADD CONSTRAINT fk6vtnpc3eexk504u61uepn40p1 FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.workspaces
    ADD CONSTRAINT fk7s4ucamxt50rjylrv4nq4s8dx FOREIGN KEY (updated_by) REFERENCES public.users(id);

ALTER TABLE ONLY public.task_labels
    ADD CONSTRAINT fk7wi3dfqb8gx9kiysuy980sbus FOREIGN KEY (task_id) REFERENCES public.tasks(id);

ALTER TABLE ONLY public.board_members
    ADD CONSTRAINT fk80hd8sx9wrhibcfwv37pvmxb6 FOREIGN KEY (user_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.tasks
    ADD CONSTRAINT fk9dgm9t7wn4w3gh57h63g712lo FOREIGN KEY (created_by) REFERENCES public.users(id);

ALTER TABLE ONLY public.workspace_invitations
    ADD CONSTRAINT fkcjk1r4awojk9f3vcc7gak8rnv FOREIGN KEY (workspace_id) REFERENCES public.workspaces(id);

ALTER TABLE ONLY public.tasks
    ADD CONSTRAINT fkekr1dgiqktpyoip3qmp6lxsit FOREIGN KEY (assignee_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.board_members
    ADD CONSTRAINT fkfqm0ki2w8yabmxwctnct8sb91 FOREIGN KEY (board_id) REFERENCES public.boards(id);

ALTER TABLE ONLY public.comments
    ADD CONSTRAINT fki7pp0331nbiwd2844kg78kfwb FOREIGN KEY (task_id) REFERENCES public.tasks(id);

ALTER TABLE ONLY public.columns
    ADD CONSTRAINT fkiylg7oiwdt1tnoff75rkbihc0 FOREIGN KEY (board_id) REFERENCES public.boards(id);

ALTER TABLE ONLY public.tasks
    ADD CONSTRAINT fkleqsyhtos46wpnhh7a1lpn38q FOREIGN KEY (column_id) REFERENCES public.columns(id);

ALTER TABLE ONLY public.task_labels
    ADD CONSTRAINT fklr49cbsj797rym78wepiid0sh FOREIGN KEY (label_id) REFERENCES public.labels(id);

ALTER TABLE ONLY public.workspaces
    ADD CONSTRAINT fklwdvhq4w0563rrp55oy8m0pcb FOREIGN KEY (created_by) REFERENCES public.users(id);

ALTER TABLE ONLY public.tasks
    ADD CONSTRAINT fkon6sr1aj536hm7a2osm25netj FOREIGN KEY (updated_by) REFERENCES public.users(id);

ALTER TABLE ONLY public.task_activities
    ADD CONSTRAINT fkorrw5sneuadasoivv5e4f1chy FOREIGN KEY (actor_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.notifications
    ADD CONSTRAINT fkqqnsjxlwleyjbxlmm213jaj3f FOREIGN KEY (recipient_id) REFERENCES public.users(id);

ALTER TABLE ONLY public.boards
    ADD CONSTRAINT fkqwgj7k9y79vuoa0sy5jagcj28 FOREIGN KEY (created_by) REFERENCES public.users(id);

ALTER TABLE ONLY public.workspace_invitations
    ADD CONSTRAINT fkrrbjl35lc9tg0i52q2b0hwdgq FOREIGN KEY (invited_by) REFERENCES public.users(id);

ALTER TABLE ONLY public.boards
    ADD CONSTRAINT fkthpwqhdcr9u32c3tkrh7isid4 FOREIGN KEY (workspace_id) REFERENCES public.workspaces(id);

ALTER TABLE ONLY public.workspace_members
    ADD CONSTRAINT fkw9hq87n3rvq2c4j47qo78i5r FOREIGN KEY (workspace_id) REFERENCES public.workspaces(id) ON DELETE CASCADE;
