begin;

insert into accounts (id, name, email, password_hash, roles) overriding system value values
    (810006, 'Approval administrator', 'approval-admin@fixture.invalid', 'fixture only', array['attendee', 'administrator']),
    (810007, 'Approval race administrator', 'approval-race@fixture.invalid', 'fixture only', array['attendee', 'administrator']);

insert into sessions (token_hash, account_id, expires_at) values
    (repeat('ab', 32), 810006, now() + interval '1 hour'),
    (repeat('ac', 32), 810007, now() + interval '1 hour');

insert into events (id, owner_id, venue_id, title, description, category, host,
                    starts_at, ends_at, deadline, capacity, status) overriding system value
select 820020 + fixture.n, 810001, 810001, 'Approval fixture ' || fixture.n, 'Approval test',
       'Academic', 'Workshop', now() + fixture.starts, now() + interval '2 days',
       now() + fixture.deadline, 2, fixture.status
from (values
    (1, interval '1 day', interval '1 hour', 'pending'),
    (2, interval '1 day', interval '1 hour', 'pending'),
    (3, interval '-1 hour', interval '-2 hours', 'pending'),
    (4, interval '1 day', interval '-1 hour', 'pending'),
    (5, interval '1 day', interval '1 hour', 'draft'),
    (6, interval '1 day', interval '1 hour', 'pending'),
    (7, interval '1 day', interval '1 hour', 'pending')
) as fixture(n, starts, deadline, status);

commit;
