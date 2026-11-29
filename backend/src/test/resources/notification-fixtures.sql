begin;
insert into accounts(id, name, email, password_hash) overriding system value values
    (810015, 'Inbox fixture attendee', 'inbox-a@fixture.invalid', 'fixture only'),
    (810016, 'Inbox fixture peer', 'inbox-b@fixture.invalid', 'fixture only');
insert into sessions(token_hash, account_id, expires_at) values
    (repeat('d0',32), 810015, now() + interval '1 hour'),
    (repeat('d1',32), 810016, now() + interval '1 hour');
insert into sessions(token_hash, account_id, expires_at, absolute_expires_at) values
    (repeat('d2',32), 810015, now() - interval '1 minute', now() + interval '1 hour'),
    (repeat('d3',32), 810015, now() + interval '1 hour', now() - interval '1 minute');
insert into notifications(account_id, event_id, kind, message)
select 810015, 820001, 'confirmed', 'Inbox fixture ' || n from generate_series(1, 101) n;
insert into notifications(account_id, event_id, kind, message)
values (810016, 820001, 'confirmed', 'Another attendee inbox');
commit;
