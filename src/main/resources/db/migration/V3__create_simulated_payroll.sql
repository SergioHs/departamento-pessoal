alter table worker
    add constraint uk_worker_id_company unique (id, company_id);

create table payroll_sheet (
    id char(36) not null,
    company_id char(36) not null,
    period_year smallint not null,
    period_month tinyint not null,
    status varchar(20) not null,
    earnings_total decimal(19,2) not null default 0.00,
    deductions_total decimal(19,2) not null default 0.00,
    net_total decimal(19,2) not null default 0.00,
    calculation_version bigint not null default 0,
    snapshot_json longtext,
    closed_at timestamp(6) null,
    created_at timestamp(6) not null,
    updated_at timestamp(6) not null,
    version bigint not null,
    primary key (id),
    constraint uk_payroll_sheet_company_period unique (company_id, period_year, period_month),
    constraint uk_payroll_sheet_id_company unique (id, company_id),
    constraint fk_payroll_sheet_company foreign key (company_id) references company (id),
    constraint chk_payroll_sheet_month check (period_month between 1 and 12),
    constraint chk_payroll_sheet_year check (period_year between 1 and 9999),
    constraint chk_payroll_sheet_amounts check (
        earnings_total >= 0 and deductions_total >= 0 and calculation_version >= 0
    ),
    constraint chk_payroll_sheet_net check (net_total = earnings_total - deductions_total),
    constraint chk_payroll_sheet_snapshot check (
        (status = 'FECHADA' and snapshot_json is not null and closed_at is not null)
        or (status <> 'FECHADA' and snapshot_json is null and closed_at is null)
    ),
    constraint chk_payroll_sheet_status check (status in ('ABERTA', 'PREVIA', 'CONFERIDA', 'FECHADA'))
);

create table payroll_entry (
    id char(36) not null,
    payroll_id char(36) not null,
    company_id char(36) not null,
    worker_id char(36) not null,
    entry_type varchar(20) not null,
    description varchar(160) not null,
    amount decimal(19,2) not null,
    created_at timestamp(6) not null,
    updated_at timestamp(6) not null,
    version bigint not null,
    primary key (id),
    constraint fk_payroll_entry_sheet_company
        foreign key (payroll_id, company_id) references payroll_sheet (id, company_id),
    constraint fk_payroll_entry_worker_company
        foreign key (worker_id, company_id) references worker (id, company_id),
    constraint chk_payroll_entry_type check (entry_type in ('PROVENTO', 'DESCONTO')),
    constraint chk_payroll_entry_amount check (amount > 0)
);

create index idx_payroll_entry_sheet on payroll_entry (payroll_id, company_id);
create index idx_payroll_entry_worker on payroll_entry (worker_id, company_id);
