--
-- PostgreSQL database dump
--

\restrict VEfGta7kdgMEiWBeU1U9ff6rUhMcfEBvG31AGNQRcPYORL1CmHUsUiL4WGtuRaW

-- Dumped from database version 16.16
-- Dumped by pg_dump version 16.16

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: ingestion; Type: SCHEMA; Schema: -; Owner: reconiq_user
--

CREATE SCHEMA ingestion;


ALTER SCHEMA ingestion OWNER TO reconiq_user;

--
-- Name: normalization; Type: SCHEMA; Schema: -; Owner: reconiq_user
--

CREATE SCHEMA normalization;


ALTER SCHEMA normalization OWNER TO reconiq_user;

--
-- Name: reconciliation; Type: SCHEMA; Schema: -; Owner: reconiq_user
--

CREATE SCHEMA reconciliation;


ALTER SCHEMA reconciliation OWNER TO reconiq_user;

--
-- Name: resolution; Type: SCHEMA; Schema: -; Owner: reconiq_user
--

CREATE SCHEMA resolution;


ALTER SCHEMA resolution OWNER TO reconiq_user;

SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: ingestion_audit_log; Type: TABLE; Schema: ingestion; Owner: reconiq_user
--

CREATE TABLE ingestion.ingestion_audit_log (
    audit_id bigint NOT NULL,
    event_id character varying(100) NOT NULL,
    source character varying(50) NOT NULL,
    status character varying(20) NOT NULL,
    processed_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    error_message text
);


ALTER TABLE ingestion.ingestion_audit_log OWNER TO reconiq_user;

--
-- Name: ingestion_audit_log_audit_id_seq; Type: SEQUENCE; Schema: ingestion; Owner: reconiq_user
--

CREATE SEQUENCE ingestion.ingestion_audit_log_audit_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE ingestion.ingestion_audit_log_audit_id_seq OWNER TO reconiq_user;

--
-- Name: ingestion_audit_log_audit_id_seq; Type: SEQUENCE OWNED BY; Schema: ingestion; Owner: reconiq_user
--

ALTER SEQUENCE ingestion.ingestion_audit_log_audit_id_seq OWNED BY ingestion.ingestion_audit_log.audit_id;


--
-- Name: raw_transaction_events; Type: TABLE; Schema: ingestion; Owner: reconiq_user
--

CREATE TABLE ingestion.raw_transaction_events (
    id bigint NOT NULL,
    event_id character varying(100) NOT NULL,
    event_type character varying(100) NOT NULL,
    source character varying(50) NOT NULL,
    event_timestamp timestamp with time zone NOT NULL,
    transaction_id character varying(100) NOT NULL,
    reference_id character varying(100),
    settlement_id character varying(100),
    amount_value numeric(15,2),
    amount_currency character varying(10),
    status character varying(50) NOT NULL,
    transaction_type character varying(50) NOT NULL,
    merchant_id character varying(100) NOT NULL,
    customer_id character varying(100) NOT NULL,
    description text,
    raw_payload jsonb NOT NULL,
    ingested_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP
);


ALTER TABLE ingestion.raw_transaction_events OWNER TO reconiq_user;

--
-- Name: raw_transaction_events_id_seq; Type: SEQUENCE; Schema: ingestion; Owner: reconiq_user
--

CREATE SEQUENCE ingestion.raw_transaction_events_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE ingestion.raw_transaction_events_id_seq OWNER TO reconiq_user;

--
-- Name: raw_transaction_events_id_seq; Type: SEQUENCE OWNED BY; Schema: ingestion; Owner: reconiq_user
--

ALTER SEQUENCE ingestion.raw_transaction_events_id_seq OWNED BY ingestion.raw_transaction_events.id;


--
-- Name: canonical_transactions; Type: TABLE; Schema: normalization; Owner: reconiq_user
--

CREATE TABLE normalization.canonical_transactions (
    event_id text NOT NULL,
    transaction_id text NOT NULL,
    source text NOT NULL,
    event_timestamp timestamp with time zone NOT NULL,
    reference_id text,
    reference_key text,
    transaction_type text,
    amount_value numeric(18,2),
    amount_currency text,
    status text,
    canonical_status text NOT NULL,
    merchant_id text,
    customer_id text,
    settlement_id text,
    description text,
    processed_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT canonical_transactions_canonical_status_check CHECK ((canonical_status = ANY (ARRAY['COMPLETED'::text, 'FAILED'::text, 'PENDING'::text, 'UNKNOWN'::text])))
);


ALTER TABLE normalization.canonical_transactions OWNER TO reconiq_user;

--
-- Name: flyway_schema_history; Type: TABLE; Schema: normalization; Owner: reconiq_user
--

CREATE TABLE normalization.flyway_schema_history (
    installed_rank integer NOT NULL,
    version character varying(50),
    description character varying(200) NOT NULL,
    type character varying(20) NOT NULL,
    script character varying(1000) NOT NULL,
    checksum integer,
    installed_by character varying(100) NOT NULL,
    installed_on timestamp without time zone DEFAULT now() NOT NULL,
    execution_time integer NOT NULL,
    success boolean NOT NULL
);


ALTER TABLE normalization.flyway_schema_history OWNER TO reconiq_user;

--
-- Name: flyway_schema_history; Type: TABLE; Schema: public; Owner: reconiq_user
--

CREATE TABLE public.flyway_schema_history (
    installed_rank integer NOT NULL,
    version character varying(50),
    description character varying(200) NOT NULL,
    type character varying(20) NOT NULL,
    script character varying(1000) NOT NULL,
    checksum integer,
    installed_by character varying(100) NOT NULL,
    installed_on timestamp without time zone DEFAULT now() NOT NULL,
    execution_time integer NOT NULL,
    success boolean NOT NULL
);


ALTER TABLE public.flyway_schema_history OWNER TO reconiq_user;

--
-- Name: match_results; Type: TABLE; Schema: reconciliation; Owner: reconiq_user
--

CREATE TABLE reconciliation.match_results (
    match_id bigint NOT NULL,
    gateway_event_id text,
    bank_event_id text,
    match_strategy text NOT NULL,
    status text NOT NULL,
    matched_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT match_results_check CHECK (((gateway_event_id IS NOT NULL) OR (bank_event_id IS NOT NULL)))
);


ALTER TABLE reconciliation.match_results OWNER TO reconiq_user;

--
-- Name: match_results_match_id_seq; Type: SEQUENCE; Schema: reconciliation; Owner: reconiq_user
--

CREATE SEQUENCE reconciliation.match_results_match_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


ALTER SEQUENCE reconciliation.match_results_match_id_seq OWNER TO reconiq_user;

--
-- Name: match_results_match_id_seq; Type: SEQUENCE OWNED BY; Schema: reconciliation; Owner: reconiq_user
--

ALTER SEQUENCE reconciliation.match_results_match_id_seq OWNED BY reconciliation.match_results.match_id;


--
-- Name: case_transaction_ids; Type: TABLE; Schema: resolution; Owner: reconiq_user
--

CREATE TABLE resolution.case_transaction_ids (
    case_id character varying(100) NOT NULL,
    "position" integer NOT NULL,
    transaction_id text NOT NULL
);


ALTER TABLE resolution.case_transaction_ids OWNER TO reconiq_user;

--
-- Name: cases; Type: TABLE; Schema: resolution; Owner: reconiq_user
--

CREATE TABLE resolution.cases (
    case_id character varying(100) NOT NULL,
    state character varying(30) NOT NULL,
    discrepancy_amount numeric(18,2) NOT NULL,
    anomaly_score numeric(10,6) NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL
);


ALTER TABLE resolution.cases OWNER TO reconiq_user;

--
-- Name: flyway_schema_history; Type: TABLE; Schema: resolution; Owner: reconiq_user
--

CREATE TABLE resolution.flyway_schema_history (
    installed_rank integer NOT NULL,
    version character varying(50),
    description character varying(200) NOT NULL,
    type character varying(20) NOT NULL,
    script character varying(1000) NOT NULL,
    checksum integer,
    installed_by character varying(100) NOT NULL,
    installed_on timestamp without time zone DEFAULT now() NOT NULL,
    execution_time integer NOT NULL,
    success boolean NOT NULL
);


ALTER TABLE resolution.flyway_schema_history OWNER TO reconiq_user;

--
-- Name: workflow_history; Type: TABLE; Schema: resolution; Owner: reconiq_user
--

CREATE TABLE resolution.workflow_history (
    history_id bigint NOT NULL,
    case_id character varying(100) NOT NULL,
    from_state character varying(30),
    to_state character varying(30) NOT NULL,
    action character varying(40),
    actor character varying(255),
    reason text,
    transitioned_at timestamp with time zone NOT NULL
);


ALTER TABLE resolution.workflow_history OWNER TO reconiq_user;

--
-- Name: workflow_history_history_id_seq; Type: SEQUENCE; Schema: resolution; Owner: reconiq_user
--

ALTER TABLE resolution.workflow_history ALTER COLUMN history_id ADD GENERATED ALWAYS AS IDENTITY (
    SEQUENCE NAME resolution.workflow_history_history_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: ingestion_audit_log audit_id; Type: DEFAULT; Schema: ingestion; Owner: reconiq_user
--

ALTER TABLE ONLY ingestion.ingestion_audit_log ALTER COLUMN audit_id SET DEFAULT nextval('ingestion.ingestion_audit_log_audit_id_seq'::regclass);


--
-- Name: raw_transaction_events id; Type: DEFAULT; Schema: ingestion; Owner: reconiq_user
--

ALTER TABLE ONLY ingestion.raw_transaction_events ALTER COLUMN id SET DEFAULT nextval('ingestion.raw_transaction_events_id_seq'::regclass);


--
-- Name: match_results match_id; Type: DEFAULT; Schema: reconciliation; Owner: reconiq_user
--

ALTER TABLE ONLY reconciliation.match_results ALTER COLUMN match_id SET DEFAULT nextval('reconciliation.match_results_match_id_seq'::regclass);


--
-- Data for Name: ingestion_audit_log; Type: TABLE DATA; Schema: ingestion; Owner: reconiq_user
--

COPY ingestion.ingestion_audit_log (audit_id, event_id, source, status, processed_at, error_message) FROM stdin;
\.


--
-- Data for Name: raw_transaction_events; Type: TABLE DATA; Schema: ingestion; Owner: reconiq_user
--

COPY ingestion.raw_transaction_events (id, event_id, event_type, source, event_timestamp, transaction_id, reference_id, settlement_id, amount_value, amount_currency, status, transaction_type, merchant_id, customer_id, description, raw_payload, ingested_at) FROM stdin;
\.


--
-- Data for Name: canonical_transactions; Type: TABLE DATA; Schema: normalization; Owner: reconiq_user
--

COPY normalization.canonical_transactions (event_id, transaction_id, source, event_timestamp, reference_id, reference_key, transaction_type, amount_value, amount_currency, status, canonical_status, merchant_id, customer_id, settlement_id, description, processed_at) FROM stdin;
evt-final-gateway-001	txn-final-001	PAYMENT_GATEWAY	2026-09-30 10:30:00+00	ref-final-001	REFFINAL001	PAYMENT	1250.50	USD	COMPLETED	UNKNOWN	merchant-final-001	customer-final-001	settle-final-001	Final matching test	2026-11-15 07:17:27.792+00
evt-final-bank-001	txn-final-001	BANK	2026-09-30 10:30:05+00	ref-final-001	REFFINAL001	PAYMENT	1250.50	USD	SUCCESS	UNKNOWN	merchant-final-001	customer-final-001	settle-final-001	Final matching test	2026-11-15 07:17:43.966+00
\.


--
-- Data for Name: flyway_schema_history; Type: TABLE DATA; Schema: normalization; Owner: reconiq_user
--

COPY normalization.flyway_schema_history (installed_rank, version, description, type, script, checksum, installed_by, installed_on, execution_time, success) FROM stdin;
0	\N	<< Flyway Schema Creation >>	SCHEMA	"normalization"	\N	reconiq_user	2026-11-15 07:16:52.897583	0	t
1	1	create canonical transactions	SQL	V1__create_canonical_transactions.sql	-232048738	reconiq_user	2026-11-15 07:16:52.952224	83	t
\.


--
-- Data for Name: flyway_schema_history; Type: TABLE DATA; Schema: public; Owner: reconiq_user
--

COPY public.flyway_schema_history (installed_rank, version, description, type, script, checksum, installed_by, installed_on, execution_time, success) FROM stdin;
1	1	create match results	SQL	V1__create_match_results.sql	-1541597039	reconiq_user	2026-12-17 11:59:58.720741	101	t
\.


--
-- Data for Name: match_results; Type: TABLE DATA; Schema: reconciliation; Owner: reconiq_user
--

COPY reconciliation.match_results (match_id, gateway_event_id, bank_event_id, match_strategy, status, matched_at) FROM stdin;
1	evt-final-gateway-001	\N	NO_MATCH	UNMATCHED	2026-12-17 06:35:02.046237+00
2	\N	evt-final-bank-001	NO_MATCH	UNMATCHED	2026-12-17 06:35:14.573075+00
\.


--
-- Data for Name: case_transaction_ids; Type: TABLE DATA; Schema: resolution; Owner: reconiq_user
--

COPY resolution.case_transaction_ids (case_id, "position", transaction_id) FROM stdin;
\.


--
-- Data for Name: cases; Type: TABLE DATA; Schema: resolution; Owner: reconiq_user
--

COPY resolution.cases (case_id, state, discrepancy_amount, anomaly_score, created_at, updated_at) FROM stdin;
\.


--
-- Data for Name: flyway_schema_history; Type: TABLE DATA; Schema: resolution; Owner: reconiq_user
--

COPY resolution.flyway_schema_history (installed_rank, version, description, type, script, checksum, installed_by, installed_on, execution_time, success) FROM stdin;
0	\N	<< Flyway Schema Creation >>	SCHEMA	"resolution"	\N	reconiq_user	2026-12-17 15:57:50.317225	0	t
1	1	create resolution tables	SQL	V1__create_resolution_tables.sql	2030608604	reconiq_user	2026-12-17 15:57:50.35446	109	t
\.


--
-- Data for Name: workflow_history; Type: TABLE DATA; Schema: resolution; Owner: reconiq_user
--

COPY resolution.workflow_history (history_id, case_id, from_state, to_state, action, actor, reason, transitioned_at) FROM stdin;
\.


--
-- Name: ingestion_audit_log_audit_id_seq; Type: SEQUENCE SET; Schema: ingestion; Owner: reconiq_user
--

SELECT pg_catalog.setval('ingestion.ingestion_audit_log_audit_id_seq', 1, false);


--
-- Name: raw_transaction_events_id_seq; Type: SEQUENCE SET; Schema: ingestion; Owner: reconiq_user
--

SELECT pg_catalog.setval('ingestion.raw_transaction_events_id_seq', 1, false);


--
-- Name: match_results_match_id_seq; Type: SEQUENCE SET; Schema: reconciliation; Owner: reconiq_user
--

SELECT pg_catalog.setval('reconciliation.match_results_match_id_seq', 2, true);


--
-- Name: workflow_history_history_id_seq; Type: SEQUENCE SET; Schema: resolution; Owner: reconiq_user
--

SELECT pg_catalog.setval('resolution.workflow_history_history_id_seq', 44, true);


--
-- Name: ingestion_audit_log ingestion_audit_log_event_id_key; Type: CONSTRAINT; Schema: ingestion; Owner: reconiq_user
--

ALTER TABLE ONLY ingestion.ingestion_audit_log
    ADD CONSTRAINT ingestion_audit_log_event_id_key UNIQUE (event_id);


--
-- Name: ingestion_audit_log ingestion_audit_log_pkey; Type: CONSTRAINT; Schema: ingestion; Owner: reconiq_user
--

ALTER TABLE ONLY ingestion.ingestion_audit_log
    ADD CONSTRAINT ingestion_audit_log_pkey PRIMARY KEY (audit_id);


--
-- Name: raw_transaction_events raw_transaction_events_event_id_key; Type: CONSTRAINT; Schema: ingestion; Owner: reconiq_user
--

ALTER TABLE ONLY ingestion.raw_transaction_events
    ADD CONSTRAINT raw_transaction_events_event_id_key UNIQUE (event_id);


--
-- Name: raw_transaction_events raw_transaction_events_pkey; Type: CONSTRAINT; Schema: ingestion; Owner: reconiq_user
--

ALTER TABLE ONLY ingestion.raw_transaction_events
    ADD CONSTRAINT raw_transaction_events_pkey PRIMARY KEY (id);


--
-- Name: canonical_transactions canonical_transactions_pkey; Type: CONSTRAINT; Schema: normalization; Owner: reconiq_user
--

ALTER TABLE ONLY normalization.canonical_transactions
    ADD CONSTRAINT canonical_transactions_pkey PRIMARY KEY (event_id);


--
-- Name: flyway_schema_history flyway_schema_history_pk; Type: CONSTRAINT; Schema: normalization; Owner: reconiq_user
--

ALTER TABLE ONLY normalization.flyway_schema_history
    ADD CONSTRAINT flyway_schema_history_pk PRIMARY KEY (installed_rank);


--
-- Name: flyway_schema_history flyway_schema_history_pk; Type: CONSTRAINT; Schema: public; Owner: reconiq_user
--

ALTER TABLE ONLY public.flyway_schema_history
    ADD CONSTRAINT flyway_schema_history_pk PRIMARY KEY (installed_rank);


--
-- Name: match_results match_results_pkey; Type: CONSTRAINT; Schema: reconciliation; Owner: reconiq_user
--

ALTER TABLE ONLY reconciliation.match_results
    ADD CONSTRAINT match_results_pkey PRIMARY KEY (match_id);


--
-- Name: cases cases_pkey; Type: CONSTRAINT; Schema: resolution; Owner: reconiq_user
--

ALTER TABLE ONLY resolution.cases
    ADD CONSTRAINT cases_pkey PRIMARY KEY (case_id);


--
-- Name: flyway_schema_history flyway_schema_history_pk; Type: CONSTRAINT; Schema: resolution; Owner: reconiq_user
--

ALTER TABLE ONLY resolution.flyway_schema_history
    ADD CONSTRAINT flyway_schema_history_pk PRIMARY KEY (installed_rank);


--
-- Name: case_transaction_ids pk_case_transaction_ids; Type: CONSTRAINT; Schema: resolution; Owner: reconiq_user
--

ALTER TABLE ONLY resolution.case_transaction_ids
    ADD CONSTRAINT pk_case_transaction_ids PRIMARY KEY (case_id, "position");


--
-- Name: workflow_history workflow_history_pkey; Type: CONSTRAINT; Schema: resolution; Owner: reconiq_user
--

ALTER TABLE ONLY resolution.workflow_history
    ADD CONSTRAINT workflow_history_pkey PRIMARY KEY (history_id);


--
-- Name: idx_raw_events_ref_id; Type: INDEX; Schema: ingestion; Owner: reconiq_user
--

CREATE INDEX idx_raw_events_ref_id ON ingestion.raw_transaction_events USING btree (reference_id);


--
-- Name: idx_raw_events_source; Type: INDEX; Schema: ingestion; Owner: reconiq_user
--

CREATE INDEX idx_raw_events_source ON ingestion.raw_transaction_events USING btree (source);


--
-- Name: idx_raw_events_timestamp; Type: INDEX; Schema: ingestion; Owner: reconiq_user
--

CREATE INDEX idx_raw_events_timestamp ON ingestion.raw_transaction_events USING btree (event_timestamp);


--
-- Name: idx_raw_events_txn_id; Type: INDEX; Schema: ingestion; Owner: reconiq_user
--

CREATE INDEX idx_raw_events_txn_id ON ingestion.raw_transaction_events USING btree (transaction_id);


--
-- Name: flyway_schema_history_s_idx; Type: INDEX; Schema: normalization; Owner: reconiq_user
--

CREATE INDEX flyway_schema_history_s_idx ON normalization.flyway_schema_history USING btree (success);


--
-- Name: idx_ct_merchant_time; Type: INDEX; Schema: normalization; Owner: reconiq_user
--

CREATE INDEX idx_ct_merchant_time ON normalization.canonical_transactions USING btree (merchant_id, event_timestamp);


--
-- Name: idx_ct_reference_id; Type: INDEX; Schema: normalization; Owner: reconiq_user
--

CREATE INDEX idx_ct_reference_id ON normalization.canonical_transactions USING btree (reference_id);


--
-- Name: idx_ct_reference_key; Type: INDEX; Schema: normalization; Owner: reconiq_user
--

CREATE INDEX idx_ct_reference_key ON normalization.canonical_transactions USING btree (reference_key);


--
-- Name: idx_ct_settlement_id; Type: INDEX; Schema: normalization; Owner: reconiq_user
--

CREATE INDEX idx_ct_settlement_id ON normalization.canonical_transactions USING btree (settlement_id);


--
-- Name: idx_ct_transaction_id; Type: INDEX; Schema: normalization; Owner: reconiq_user
--

CREATE INDEX idx_ct_transaction_id ON normalization.canonical_transactions USING btree (transaction_id);


--
-- Name: flyway_schema_history_s_idx; Type: INDEX; Schema: public; Owner: reconiq_user
--

CREATE INDEX flyway_schema_history_s_idx ON public.flyway_schema_history USING btree (success);


--
-- Name: idx_match_results_bank_event; Type: INDEX; Schema: reconciliation; Owner: reconiq_user
--

CREATE INDEX idx_match_results_bank_event ON reconciliation.match_results USING btree (bank_event_id);


--
-- Name: idx_match_results_gateway_event; Type: INDEX; Schema: reconciliation; Owner: reconiq_user
--

CREATE INDEX idx_match_results_gateway_event ON reconciliation.match_results USING btree (gateway_event_id);


--
-- Name: uq_match_results_identity; Type: INDEX; Schema: reconciliation; Owner: reconiq_user
--

CREATE UNIQUE INDEX uq_match_results_identity ON reconciliation.match_results USING btree (COALESCE(gateway_event_id, ''::text), COALESCE(bank_event_id, ''::text), match_strategy, status);


--
-- Name: flyway_schema_history_s_idx; Type: INDEX; Schema: resolution; Owner: reconiq_user
--

CREATE INDEX flyway_schema_history_s_idx ON resolution.flyway_schema_history USING btree (success);


--
-- Name: idx_case_transaction_ids_transaction; Type: INDEX; Schema: resolution; Owner: reconiq_user
--

CREATE INDEX idx_case_transaction_ids_transaction ON resolution.case_transaction_ids USING btree (transaction_id);


--
-- Name: idx_cases_state; Type: INDEX; Schema: resolution; Owner: reconiq_user
--

CREATE INDEX idx_cases_state ON resolution.cases USING btree (state);


--
-- Name: idx_workflow_history_case_time; Type: INDEX; Schema: resolution; Owner: reconiq_user
--

CREATE INDEX idx_workflow_history_case_time ON resolution.workflow_history USING btree (case_id, transitioned_at, history_id);


--
-- Name: case_transaction_ids fk_case_transaction_ids_case; Type: FK CONSTRAINT; Schema: resolution; Owner: reconiq_user
--

ALTER TABLE ONLY resolution.case_transaction_ids
    ADD CONSTRAINT fk_case_transaction_ids_case FOREIGN KEY (case_id) REFERENCES resolution.cases(case_id) ON DELETE CASCADE;


--
-- Name: workflow_history fk_workflow_history_case; Type: FK CONSTRAINT; Schema: resolution; Owner: reconiq_user
--

ALTER TABLE ONLY resolution.workflow_history
    ADD CONSTRAINT fk_workflow_history_case FOREIGN KEY (case_id) REFERENCES resolution.cases(case_id) ON DELETE RESTRICT;


--
-- PostgreSQL database dump complete
--

\unrestrict VEfGta7kdgMEiWBeU1U9ff6rUhMcfEBvG31AGNQRcPYORL1CmHUsUiL4WGtuRaW

