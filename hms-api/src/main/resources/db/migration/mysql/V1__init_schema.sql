-- HMS schema v1 (mysql). Generated from the JPA entities with Hibernate's mysql dialect, then reviewed.
-- Change the schema only with new versioned migrations (V2__..., V3__...).


create table admission (
    billed bit not null,
    admitted_at datetime(6) not null,
    bed_id bigint not null,
    created_at datetime(6) not null,
    discharged_at datetime(6),
    doctor_id bigint not null,
    id bigint not null auto_increment,
    patient_id bigint not null,
    updated_at datetime(6) not null,
    version bigint not null,
    created_by varchar(254),
    updated_by varchar(254),
    reason varchar(300) not null,
    discharge_summary varchar(4000),
    status enum ('ADMITTED','DISCHARGED') not null,
    primary key (id)
) engine=InnoDB;

create table adt_event (
    admission_id bigint not null,
    at datetime(6) not null,
    id bigint not null auto_increment,
    patient_id bigint not null,
    from_bed varchar(60),
    to_bed varchar(60),
    type enum ('ADMIT','DISCHARGE','TRANSFER') not null,
    primary key (id)
) engine=InnoDB;

create table ambulance (
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    updated_at datetime(6) not null,
    version bigint not null,
    driver_phone varchar(20) not null,
    vehicle_number varchar(20) not null,
    driver_name varchar(100) not null,
    created_by varchar(254),
    updated_by varchar(254),
    status enum ('AVAILABLE','DISPATCHED','MAINTENANCE') not null,
    type enum ('ALS','BLS') not null,
    primary key (id)
) engine=InnoDB;

create table ambulance_dispatch (
    ambulance_id bigint not null,
    arrived_at datetime(6),
    completed_at datetime(6),
    dispatched_at datetime(6) not null,
    id bigint not null auto_increment,
    caller_phone varchar(20) not null,
    vehicle_number varchar(20) not null,
    complaint varchar(300),
    pickup_address varchar(300) not null,
    priority enum ('CRITICAL','ROUTINE','URGENT') not null,
    state enum ('ARRIVED_SCENE','CANCELLED','COMPLETED','EN_ROUTE') not null,
    primary key (id)
) engine=InnoDB;

create table appointment (
    no_show_risk integer not null,
    reminder_sent bit not null,
    checked_in_at datetime(6),
    created_at datetime(6) not null,
    doctor_id bigint not null,
    end_time datetime(6) not null,
    id bigint not null auto_increment,
    patient_id bigint not null,
    start_time datetime(6) not null,
    updated_at datetime(6) not null,
    version bigint not null,
    telemedicine_token varchar(64),
    created_by varchar(254),
    updated_by varchar(254),
    cancel_reason varchar(300),
    reason varchar(300),
    mode enum ('IN_PERSON','TELEMEDICINE') not null,
    status enum ('BOOKED','CANCELLED','CHECKED_IN','COMPLETED','IN_PROGRESS','NO_SHOW') not null,
    primary key (id)
) engine=InnoDB;

create table audit_event (
    at datetime(6) not null,
    id bigint not null auto_increment,
    resource_id bigint,
    action varchar(40) not null,
    resource_type varchar(60) not null,
    client_ip varchar(64),
    hash varchar(64) not null,
    prev_hash varchar(64) not null,
    actor varchar(254) not null,
    details varchar(500),
    primary key (id)
) engine=InnoDB;

create table bed (
    daily_rate decimal(10,2) not null,
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    updated_at datetime(6) not null,
    version bigint not null,
    bed_number varchar(10) not null,
    ward varchar(40) not null,
    created_by varchar(254),
    updated_by varchar(254),
    status enum ('AVAILABLE','CLEANING','MAINTENANCE','OCCUPIED') not null,
    type enum ('GENERAL','ICU','ISOLATION','NICU','PRIVATE','SEMI_PRIVATE') not null,
    primary key (id)
) engine=InnoDB;

create table blood_donor (
    date_of_birth date not null,
    last_donation_date date,
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    updated_at datetime(6) not null,
    version bigint not null,
    phone varchar(20),
    full_name varchar(100) not null,
    created_by varchar(254),
    updated_by varchar(254),
    blood_group enum ('AB_NEG','AB_POS','A_NEG','A_POS','B_NEG','B_POS','O_NEG','O_POS') not null,
    primary key (id)
) engine=InnoDB;

create table blood_unit (
    collected_on date not null,
    expires_on date not null,
    created_at datetime(6) not null,
    donor_id bigint,
    id bigint not null auto_increment,
    issued_to_patient_id bigint,
    updated_at datetime(6) not null,
    version bigint not null,
    unit_number varchar(20) not null,
    created_by varchar(254),
    issued_by varchar(254),
    updated_by varchar(254),
    verified_by varchar(254),
    discard_reason varchar(300),
    blood_group enum ('AB_NEG','AB_POS','A_NEG','A_POS','B_NEG','B_POS','O_NEG','O_POS') not null,
    component enum ('PLASMA','PLATELETS','RED_CELLS') not null,
    status enum ('AVAILABLE','DISCARDED','ISSUED','RESERVED') not null,
    primary key (id)
) engine=InnoDB;

create table break_glass_grant (
    expires_at datetime(6) not null,
    granted_at datetime(6) not null,
    id bigint not null auto_increment,
    patient_id bigint not null,
    reviewed_at datetime(6),
    staff_id bigint not null,
    reviewed_by varchar(254),
    staff_email varchar(254) not null,
    justification varchar(500) not null,
    review_note varchar(500),
    reason_code enum ('CONSULT_REQUEST','CONTINUITY_OF_CARE','EMERGENCY_TREATMENT','OTHER') not null,
    primary key (id)
) engine=InnoDB;

create table doctor (
    active bit not null,
    consultation_fee decimal(10,2) not null,
    slot_minutes integer not null,
    telemedicine_enabled bit not null,
    work_end time(0) not null,
    work_start time(0) not null,
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    staff_user_id bigint,
    updated_at datetime(6) not null,
    version bigint not null,
    phone varchar(20),
    license_number varchar(30),
    department varchar(80) not null,
    specialization varchar(80) not null,
    working_days varchar(80) not null,
    full_name varchar(100) not null,
    created_by varchar(254),
    updated_by varchar(254),
    primary key (id)
) engine=InnoDB;

create table invoice (
    amount_paid decimal(12,2) not null,
    currency varchar(3),
    discount decimal(12,2) not null,
    insurance_pays decimal(12,2) not null,
    patient_pays decimal(12,2) not null,
    subtotal decimal(12,2) not null,
    tax decimal(12,2) not null,
    total decimal(12,2) not null,
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    patient_id bigint not null,
    updated_at datetime(6) not null,
    version bigint not null,
    invoice_number varchar(20),
    created_by varchar(254),
    updated_by varchar(254),
    void_reason varchar(300),
    status enum ('ISSUED','PAID','PARTIALLY_PAID','VOID') not null,
    primary key (id)
) engine=InnoDB;

create table invoice_line (
    insurable bit not null,
    line_no integer not null,
    quantity integer not null,
    unit_price decimal(12,2) not null,
    invoice_id bigint not null,
    description varchar(200) not null,
    category enum ('AMBULANCE','BLOOD','CONSULTATION','LAB','OTHER','PHARMACY','PROCEDURE','ROOM') not null,
    primary key (line_no, invoice_id),
    check ((line_no>=0))
) engine=InnoDB;

create table invoice_payment (
    amount decimal(12,2) not null,
    payment_no integer not null,
    invoice_id bigint not null,
    paid_at datetime(6) not null,
    reference varchar(60),
    method enum ('BANK_TRANSFER','CARD','CASH','INSURANCE','UPI') not null,
    primary key (payment_no, invoice_id),
    check ((payment_no>=0))
) engine=InnoDB;

create table lab_order (
    billed bit not null,
    critical_escalated bit not null,
    result_value decimal(12,3),
    urgent bit not null,
    collected_at datetime(6),
    created_at datetime(6) not null,
    critical_acknowledged_at datetime(6),
    id bigint not null auto_increment,
    patient_id bigint not null,
    resulted_at datetime(6),
    test_id bigint not null,
    updated_at datetime(6) not null,
    version bigint not null,
    specimen_barcode varchar(40),
    created_by varchar(254),
    critical_acknowledged_by varchar(254),
    resulted_by varchar(254),
    updated_by varchar(254),
    result_comment varchar(500),
    flag enum ('H','HH','L','LL','N'),
    status enum ('CANCELLED','COLLECTED','ORDERED','RESULTED') not null,
    primary key (id)
) engine=InnoDB;

create table lab_test (
    critical_high decimal(12,3),
    critical_low decimal(12,3),
    price decimal(10,2) not null,
    ref_high decimal(12,3),
    ref_low decimal(12,3),
    id bigint not null auto_increment,
    loinc_code varchar(20) not null,
    unit varchar(30) not null,
    name varchar(120) not null,
    primary key (id)
) engine=InnoDB;

create table notification (
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    patient_id bigint,
    read_at datetime(6),
    audience_role varchar(20) not null,
    type varchar(30) not null,
    read_by varchar(254),
    message varchar(500) not null,
    primary key (id)
) engine=InnoDB;

create table patient (
    active bit not null,
    consent_to_contact bit not null,
    consent_to_share bit not null,
    date_of_birth date not null,
    insurance_coverage decimal(4,2),
    restricted bit not null,
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    updated_at datetime(6) not null,
    version bigint not null,
    emergency_contact_phone varchar(20),
    mrn varchar(20),
    phone varchar(20),
    first_name varchar(60) not null,
    last_name varchar(60) not null,
    emergency_contact_name varchar(100),
    insurance_provider varchar(100),
    created_by varchar(254),
    email varchar(254),
    updated_by varchar(254),
    allergies varchar(500),
    address varchar(1000),
    chronic_conditions varchar(1000),
    insurance_policy_number varchar(1000),
    blood_group enum ('AB_NEG','AB_POS','A_NEG','A_POS','B_NEG','B_POS','O_NEG','O_POS'),
    gender enum ('FEMALE','MALE','OTHER','UNKNOWN') not null,
    primary key (id)
) engine=InnoDB;

create table prescription (
    created_at datetime(6) not null,
    doctor_id bigint not null,
    id bigint not null auto_increment,
    patient_id bigint not null,
    updated_at datetime(6) not null,
    version bigint not null,
    created_by varchar(254),
    updated_by varchar(254),
    override_reason varchar(500),
    diagnosis varchar(1000),
    safety_warnings varchar(2000),
    status enum ('ACTIVE','CANCELLED','COMPLETED') not null,
    primary key (id)
) engine=InnoDB;

create table prescription_item (
    duration_days integer,
    line_no integer not null,
    prescription_id bigint not null,
    rx_norm_code varchar(20),
    route varchar(30) not null,
    dose varchar(40) not null,
    frequency varchar(40) not null,
    drug varchar(100) not null,
    instructions varchar(200),
    primary key (line_no, prescription_id),
    check ((line_no>=0))
) engine=InnoDB;

create table staff_user (
    active bit not null,
    failed_logins integer not null,
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    last_login_at datetime(6),
    locked_until datetime(6),
    updated_at datetime(6) not null,
    version bigint not null,
    full_name varchar(100) not null,
    created_by varchar(254),
    email varchar(254) not null,
    updated_by varchar(254),
    password_hash varchar(255) not null,
    role enum ('ADMIN','BILLING','DOCTOR','LAB_TECH','NURSE','PHARMACIST','RECEPTIONIST') not null,
    primary key (id)
) engine=InnoDB;

create table stock_batch (
    controlled_substance bit not null,
    expiry_date date,
    quantity integer not null,
    reorder_level integer not null,
    unit_price decimal(10,2) not null,
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    updated_at datetime(6) not null,
    version bigint not null,
    unit varchar(20) not null,
    batch_no varchar(40) not null,
    item_name varchar(100) not null,
    created_by varchar(254),
    updated_by varchar(254),
    category enum ('CONSUMABLE','EQUIPMENT','MEDICINE') not null,
    primary key (id)
) engine=InnoDB;

create table vital_signs (
    diastolic_bp integer not null,
    news2_score integer not null,
    on_oxygen bit not null,
    pulse integer not null,
    respiration_rate integer not null,
    scale2 bit not null,
    spo2 integer not null,
    systolic_bp integer not null,
    temperaturec float(53) not null,
    id bigint not null auto_increment,
    patient_id bigint not null,
    recorded_at datetime(6) not null,
    recorded_by varchar(254) not null,
    consciousness enum ('ALERT','NEW_CONFUSION','PAIN','UNRESPONSIVE','VOICE'),
    news2_risk enum ('HIGH','LOW','LOW_MEDIUM','MEDIUM'),
    primary key (id)
) engine=InnoDB;

alter table ambulance 
   add constraint UKd393p5i5nxbeih7bl9itixg5x unique (vehicle_number);

create index idx_appt_doctor_time 
   on appointment (doctor_id, start_time);

create index idx_appt_patient 
   on appointment (patient_id);

create index idx_audit_resource 
   on audit_event (resource_type, resource_id);

create index idx_audit_at 
   on audit_event (at);

alter table bed 
   add constraint UKltn8ey0ok5l3vjd930024fl05 unique (ward, bed_number);

alter table blood_unit 
   add constraint UKh3s7884jg8r09g7mbah40tnui unique (unit_number);

alter table invoice 
   add constraint UKt6xkdjx1qtd5whp2iljdfn2yj unique (invoice_number);

alter table lab_test 
   add constraint UKnsxqviq4u9js71rktqvo1ewi8 unique (loinc_code);

create index idx_notification_role 
   on notification (audience_role, read_at);

create index idx_patient_name 
   on patient (last_name, first_name);

create index idx_patient_phone 
   on patient (phone);

alter table patient 
   add constraint UKf90vlwlmyhb5s0d6ygqck23on unique (mrn);

alter table staff_user 
   add constraint UK3mjymeday597x1xfltilkjqo5 unique (email);

alter table stock_batch 
   add constraint UK1lbmcst3m0xqot4wyowwu2weh unique (item_name, batch_no);

alter table admission 
   add constraint FKqi7hetb5f8mblyma0kd4b6j4b 
   foreign key (doctor_id) 
   references doctor (id);

alter table admission 
   add constraint FKmj5ink9eeapgq55k6yrabtato 
   foreign key (bed_id) 
   references bed (id);

alter table admission 
   add constraint FKnw6xm39vjtktr3836dq1oskbf 
   foreign key (patient_id) 
   references patient (id);

alter table appointment 
   add constraint FKoeb98n82eph1dx43v3y2bcmsl 
   foreign key (doctor_id) 
   references doctor (id);

alter table appointment 
   add constraint FK4apif2ewfyf14077ichee8g06 
   foreign key (patient_id) 
   references patient (id);

alter table invoice 
   add constraint FKooyykfsat84yeqr06yx3h5392 
   foreign key (patient_id) 
   references patient (id);

alter table invoice_line 
   add constraint FKfnwks1ouvwbttl0fklxsem7ik 
   foreign key (invoice_id) 
   references invoice (id);

alter table invoice_payment 
   add constraint FKkopeu965ps1ljahtib8n8nub2 
   foreign key (invoice_id) 
   references invoice (id);

alter table lab_order 
   add constraint FK39tx4ti1irlt5totq8sd379ht 
   foreign key (patient_id) 
   references patient (id);

alter table lab_order 
   add constraint FKgnxa2sxqau0s0lkkg7kf0cxk9 
   foreign key (test_id) 
   references lab_test (id);

alter table prescription 
   add constraint FK1ppr8greedyrey8nchpr0v4dn 
   foreign key (doctor_id) 
   references doctor (id);

alter table prescription 
   add constraint FKqrlh184tfvdi95erwl65p4xj3 
   foreign key (patient_id) 
   references patient (id);

alter table prescription_item 
   add constraint FKeykn9e2g6nbmvwhqbrdm3jb2p 
   foreign key (prescription_id) 
   references prescription (id);
