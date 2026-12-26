-- 같은 이벤트의 이중 라우팅을 uk_routing_jobs_event_key가 막는다.
-- 시각은 UTC다.
create table routing_jobs (
    id binary(16) not null,
    event_key varchar(100) not null,
    kind varchar(20) not null,
    story_id varchar(36) not null,
    status varchar(20) not null,
    `cursor` varchar(255),
    target_count int not null,
    published_count int not null,
    created_at datetime(6) not null,
    updated_at datetime(6) not null,
    completed_at datetime(6),
    primary key (id),
    constraint uk_routing_jobs_event_key unique (event_key)
) engine=InnoDB default charset=utf8mb4 collate=utf8mb4_bin;
