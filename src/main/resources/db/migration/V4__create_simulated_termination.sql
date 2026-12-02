create table simulated_termination (
    id char(36) not null,
    company_id char(36) not null,
    worker_id char(36) not null,
    open_worker_id char(36),
    termination_date date not null,
    termination_type varchar(40) not null,
    reference_salary decimal(19,2) not null,
    worked_days integer not null,
    thirteenth_months integer not null,
    vacation_months integer not null,
    vacation_days integer not null,
    notice_days integer not null,
    other_earnings decimal(19,2) not null,
    other_deductions decimal(19,2) not null,
    saldo_salario decimal(19,2) not null,
    decimo_terceiro decimal(19,2) not null,
    ferias_proporcionais decimal(19,2) not null,
    adicional_ferias_proporcionais decimal(19,2) not null,
    ferias_abono decimal(19,2) not null,
    adicional_ferias_abono decimal(19,2) not null,
    aviso_indenizado decimal(19,2) not null,
    earnings_total decimal(19,2) not null,
    deductions_total decimal(19,2) not null,
    net_total decimal(19,2) not null,
    status varchar(20) not null,
    calculation_version bigint not null,
    snapshot_json longtext,
    closed_at timestamp(6) null,
    created_at timestamp(6) not null,
    updated_at timestamp(6) not null,
    version bigint not null,
    primary key (id),
    constraint fk_termination_company foreign key (company_id) references company (id),
    constraint fk_termination_worker_company foreign key (worker_id, company_id) references worker (id, company_id),
    constraint uk_termination_open_worker unique (company_id, open_worker_id),
    constraint chk_termination_state check (
        (status = 'ABERTA' and open_worker_id is not null and open_worker_id = worker_id
            and snapshot_json is null and closed_at is null)
        or (status = 'FECHADA' and open_worker_id is null and snapshot_json is not null and closed_at is not null)
    ),
    constraint chk_termination_type check (termination_type in (
        'DISPENSA_SEM_JUSTA_CAUSA', 'PEDIDO_DE_DEMISSAO', 'JUSTA_CAUSA', 'ACORDO_MUTUO', 'TERMINO_DE_CONTRATO'
    )),
    constraint chk_termination_inputs check (
        reference_salary > 0 and worked_days between 0 and 30 and thirteenth_months between 0 and 12
        and vacation_months between 0 and 12 and vacation_days between 0 and 30
        and notice_days between 0 and 90 and other_earnings >= 0 and other_deductions >= 0
    ),
    constraint chk_termination_amounts check (
        saldo_salario >= 0 and decimo_terceiro >= 0 and ferias_proporcionais >= 0
        and adicional_ferias_proporcionais >= 0 and ferias_abono >= 0 and adicional_ferias_abono >= 0
        and aviso_indenizado >= 0 and earnings_total >= 0 and deductions_total >= 0 and calculation_version > 0
    ),
    constraint chk_termination_totals check (
        earnings_total = saldo_salario + decimo_terceiro + ferias_proporcionais
            + adicional_ferias_proporcionais + ferias_abono + adicional_ferias_abono
            + aviso_indenizado + other_earnings
        and deductions_total = other_deductions and net_total = earnings_total - deductions_total
    )
);

create index idx_termination_worker on simulated_termination (worker_id, company_id);
