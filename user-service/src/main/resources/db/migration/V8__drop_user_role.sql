drop table admin_credentials;

-- 관리자 계정이던 users 행과 그 계정의 구독, 채널 바인딩
delete sc
from subscription_channels sc
    join subscriptions s on s.id = sc.subscription_id
    join users u on u.id = s.user_id
where u.role = 'ADMIN';

delete s
from subscriptions s
    join users u on u.id = s.user_id
where u.role = 'ADMIN';

delete b
from channel_bindings b
    join users u on u.id = b.user_id
where u.role = 'ADMIN';

delete from users where role = 'ADMIN';

alter table users
    drop check chk_users_admin_is_local,
    drop column role;
