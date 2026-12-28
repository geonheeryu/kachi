create table admins (
    id            binary(16)   not null,
    singleton     tinyint      not null default 1,
    login_id      varchar(50)  not null,
    password_hash varchar(255) not null,
    attempt_count int          not null,
    locked_until  datetime(6),
    primary key (id),
    constraint uk_admins_singleton unique (singleton),
    constraint chk_admins_singleton check (singleton = 1)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_unicode_ci;
