create table withdrawn_users (
    user_id      binary(16)  not null,
    withdrawn_at datetime(6) not null,
    primary key (user_id)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_unicode_ci;

create table kakao_unlink_requests (
    user_id         binary(16)   not null,
    kakao_member_id varchar(255) not null,
    requested_at    datetime(6)  not null,
    primary key (user_id),
    constraint uk_kakao_unlink_requests_kakao_member_id unique (kakao_member_id),
    constraint fk_kakao_unlink_requests_user_id foreign key (user_id) references withdrawn_users (user_id),
    index idx_kakao_unlink_requests_requested_at (requested_at)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_unicode_ci;
