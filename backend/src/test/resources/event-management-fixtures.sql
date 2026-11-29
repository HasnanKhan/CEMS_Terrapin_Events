begin;
insert into accounts (id, name, email, password_hash, roles) overriding system value values
    (810013, 'Event organizer B', 'event-owner-b@fixture.invalid', 'fixture only', array['attendee', 'organizer']),
    (810014, 'Event organizer C', 'event-owner-c@fixture.invalid', 'fixture only', array['attendee', 'organizer']),
    (810022, 'Event read organizer', 'event-read@fixture.invalid', 'fixture only', array['attendee', 'organizer']);
insert into sessions (token_hash, account_id, expires_at) values
    (repeat('c0', 32), 810013, now() + interval '1 hour'),
    (repeat('c1', 32), 810014, now() + interval '1 hour'),
    (repeat('c2', 32), 810022, now() + interval '1 hour'),
    (repeat('c3', 32), 810022, now() - interval '1 hour');
insert into events (owner_id, venue_id, title, description, category, host, starts_at, ends_at, deadline, capacity, status)
select 810014, 810001, 'Pending limit fixture ' || n, 'Fixture event', 'Academic', 'Workshop',
    now() + interval '1 day', now() + interval '2 days', now() + interval '1 hour', 1, 'pending'
from generate_series(1, 4) n;

insert into events (id, owner_id, venue_id, title, description, category, host, starts_at, ends_at,
                    deadline, capacity, status, submitted_at) overriding system value
select item.id, 810022, 810001, item.title, 'Private event fixture', 'Academic', 'Workshop',
    now() + interval '1 day', now() + interval '2 days', now() + interval '1 hour', 1, item.status, item.submitted
from (values (820101, 'Private draft for event reads', 'draft', null::timestamptz),
             (820102, 'Second submission fixture', 'pending', now() - interval '1 hour'),
             (820103, 'First submission fixture', 'pending', now() - interval '2 hours')) item(id, title, status, submitted);
commit;
