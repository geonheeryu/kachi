alter table admins
    add column login_version int not null after password_hash;
