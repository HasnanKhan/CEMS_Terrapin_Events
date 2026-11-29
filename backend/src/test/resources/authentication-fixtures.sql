-- Generated with the Next.js password helper and Node scrypt respectively.
insert into accounts (id, name, email, password_hash, active) overriding system value values
  (810020, 'Existing Argon2 user', 'existing-argon@umd.edu',
   '$argon2id$v=19$m=19456,t=2,p=1$QtBI/zvI5jJrDf+QveoHZQ$41ZD68FL61qJnGl+jJGZnTdLKEJvX+MH0hxucERhXJ8', true),
  (810021, 'Existing scrypt user', 'existing-scrypt@umd.edu',
   '0123456789abcdef0123456789abcdef:1ab02bfe7b379dccfe8a58e56412e408679bd7abce6f8cd763efeeeb10c170d8b792bade7769768dd2d33c088ccf667a026612a70e2b9afe7ea50cd2e7b9d1df', true);
