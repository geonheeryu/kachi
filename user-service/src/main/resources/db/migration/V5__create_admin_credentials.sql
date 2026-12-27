alter table users
    add constraint chk_users_admin_is_local check (role <> 'ADMIN' or auth_provider = 'LOCAL');

create table admin_credentials (
    user_id       binary(16)   not null,
    password_hash varchar(255) not null,
    attempt_count int          not null,
    locked_until  datetime(6),
    primary key (user_id),
    constraint fk_admin_credentials_user_id foreign key (user_id) references users (id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_unicode_ci;
