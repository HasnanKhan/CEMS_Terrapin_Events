begin;

insert into accounts (id, name, email, password_hash, roles) overriding system value values
    (810008, 'Registration organizer', 'seat-owner@fixture.invalid', 'fixture only', array['attendee', 'organizer']),
    (810009, 'Registration attendee A', 'seat-a@fixture.invalid', 'fixture only', array['attendee']),
    (810010, 'Registration attendee B', 'seat-b@fixture.invalid', 'fixture only', array['attendee']),
    (810011, 'Registration attendee C', 'seat-c@fixture.invalid', 'fixture only', array['attendee']),
    (810012, 'Malformed fixture roles', 'seat-roles@fixture.invalid', 'fixture only', array[null::text]);

insert into sessions (token_hash, account_id, expires_at) values
    (repeat('b0', 32), 810008, now() + interval '1 hour'),
    (repeat('b1', 32), 810009, now() + interval '1 hour'),
    (repeat('b2', 32), 810010, now() + interval '1 hour'),
    (repeat('b3', 32), 810011, now() + interval '1 hour'),
    (repeat('b4', 32), 810012, now() + interval '1 hour');

insert into events (id, owner_id, venue_id, title, description, category, host,
                    starts_at, ends_at, deadline, capacity, status) overriding system value
select 820028 + fixture.n, 810008, 810001, 'Registration fixture ' || fixture.n, 'Registration test',
       'Academic', 'Workshop', now() + fixture.starts, now() + interval '2 days',
       now() + fixture.deadline, 1, fixture.status
from (values
    (0, interval '1 day', interval '1 hour', 'published'),
    (1, interval '1 day', interval '1 hour', 'published'),
    (2, interval '1 day', interval '-1 hour', 'published'),
    (3, interval '-1 hour', interval '-2 hours', 'published'),
    (4, interval '1 day', interval '1 hour', 'published'),
    (5, interval '1 day', interval '1 hour', 'published'),
    (6, interval '1 day', interval '1 hour', 'published')
) as fixture(n, starts, deadline, status);

insert into registrations (event_id, account_id, status) values (820031, 810009, 'confirmed');
insert into registrations (event_id, account_id, status, cancelled_at) values
    (820034, 810009, 'confirmed', null),
    (820034, 810010, 'waitlisted', null),
    (820034, 810011, 'cancelled', now());

commit;
