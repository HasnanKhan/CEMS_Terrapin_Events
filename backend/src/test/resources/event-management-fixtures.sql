begin;
insert into accounts (id, name, email, password_hash, roles) overriding system value values
    (810013, 'Event organizer B', 'event-owner-b@fixture.invalid', 'fixture only', array['attendee', 'organizer']),
    (810014, 'Event organizer C', 'event-owner-c@fixture.invalid', 'fixture only', array['attendee', 'organizer']);
insert into sessions (token_hash, account_id, expires_at) values
    (repeat('c0', 32), 810013, now() + interval '1 hour'),
    (repeat('c1', 32), 810014, now() + interval '1 hour');
insert into events (owner_id, venue_id, title, description, category, host, starts_at, ends_at, deadline, capacity, status)
select 810014, 810001, 'Pending limit fixture ' || n, 'Fixture event', 'Academic', 'Workshop',
    now() + interval '1 day', now() + interval '2 days', now() + interval '1 hour', 1, 'pending'
from generate_series(1, 4) n;
commit;
