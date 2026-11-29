begin;
insert into accounts (id,name,email,password_hash,roles) overriding system value values
    (810017,'System administrator A','system-a@fixture.invalid','fixture only',array['attendee','system_admin']),
    (810018,'System administrator B','system-b@fixture.invalid','fixture only',array['attendee','system_admin']),
    (810019,'Managed attendee','managed@fixture.invalid','fixture only',array['attendee']);
insert into sessions (token_hash,account_id,expires_at) values
    (repeat('e0',32),810017,now()+interval '1 hour'),
    (repeat('e1',32),810018,now()+interval '1 hour'),
    (repeat('e2',32),810019,now()+interval '1 hour');
commit;
