-- Seed Script: scripts/seed-catalog-books.sql
-- Idempotent insert of 20 benchmark technical books into bookstore_catalog_service_db

-- 1. Genres
INSERT INTO Genre (name) VALUES 
    ('Software Engineering'),
    ('Cloud Computing'),
    ('Distributed Systems'),
    ('Databases'),
    ('Programming'),
    ('System Design')
ON CONFLICT (name) DO NOTHING;

-- 2. Authors
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'uq_author_name'
    ) THEN
        ALTER TABLE author ADD CONSTRAINT uq_author_name UNIQUE (name);
    END IF;
END $$;

INSERT INTO Author (name, bio) VALUES
    ('Bill Wilder', 'Cloud architecture specialist and Azure MVP.'),
    ('Sam Newman', 'Author of Building Microservices and Monolith to Microservices.'),
    ('Robert C. Martin', 'Uncle Bob, co-author of Agile Manifesto and author of Clean Code.'),
    ('Sandro Mancuso', 'Software craftsman and founder of London Software Craftsmanship Community.'),
    ('Martin Kleppmann', 'Researcher in distributed systems and author of Designing Data-Intensive Applications.'),
    ('Donald Knuth', 'Renowned computer scientist and author of The Art of Computer Programming.'),
    ('Alex Xu', 'Software engineer and author of the System Design Interview series.'),
    ('Alex Petrov', 'Database engineer and author of Database Internals.'),
    ('Luciano Ramalho', 'Principal Consultant at Thoughtworks and author of Fluent Python.'),
    ('Baron Schwartz', 'Founder and CEO of VividCortex, high-performance database authority.'),
    ('Martin Fowler', 'Chief Scientist at Thoughtworks and author of Refactoring.'),
    ('Eric Evans', 'Domain-Driven Design pioneer and founder of Domain Language.'),
    ('Michael T. Nygard', 'VP of Engineering and author of Release It!.')
ON CONFLICT (name) DO UPDATE SET bio = EXCLUDED.bio;

-- 3. Books
INSERT INTO Book (title, price, stock, isbn, published_date, image_path, description, purchase_count) VALUES
('Cloud Architecture Patterns', 49.99, 100, '978-0-01-000001-1', '2023-01-15', 'cloud_patterns.jpg',
 'Comprehensive design patterns and architectural solutions for resilient cloud systems.', 150),

('Enterprise Cloud Architecture', 54.99, 80, '978-0-01-000002-2', '2023-03-20', 'enterprise_cloud.jpg',
 'Building scalable enterprise applications and infrastructure in multi-cloud environments.', 40),

('Cloud Native Architecture', 45.00, 60, '978-0-01-000003-3', '2023-05-10', 'cloud_native.jpg',
 'Modern microservices, containers, and serverless architectures on modern cloud platforms.', 10),

('Architecting Distributed Systems', 59.99, 50, '978-0-01-000004-4', '2022-11-01', 'distributed_systems.jpg',
 'Patterns for building high-availability distributed systems and fault-tolerant computing.', 80),

('Software Systems Architecture', 52.50, 70, '978-0-01-000005-5', '2022-08-15', 'systems_architecture.jpg',
 'Foundations of software engineering architecture and large-scale system decomposition.', 20),

('The Art of Computer Programming', 89.99, 40, '978-0-01-000006-6', '2021-04-10', 'art_programming.jpg',
 'Fundamental algorithms and mathematical structures in the art of computing.', 300),

('The Art of Systems Architecture', 65.00, 35, '978-0-01-000007-7', '2022-02-18', 'art_systems.jpg',
 'Mastering the heuristics and artistic discipline of complex systems design.', 25),

('Building Microservices', 48.00, 90, '978-0-01-000010-0', '2021-09-01', 'building_microservices.jpg',
 'Designing fine-grained distributed systems and decoupled services.', 220),

('Clean Code: A Handbook of Agile Software Craftsmanship', 44.99, 120, '978-0-01-000011-1', '2020-08-01', 'clean_code.jpg',
 'Writing maintainable, professional code through craftsmanship and discipline.', 450),

('The Software Craftsman', 39.99, 85, '978-0-01-000012-2', '2021-06-15', 'software_craftsman.jpg',
 'Professionalism, pragmatism, and clean code principles for software developers.', 60),

('Python Programming Fundamentals', 35.00, 110, '978-0-01-000013-3', '2022-01-10', 'python_fundamentals.jpg',
 'Hands-on guide to Python scripting, data structures, and algorithmic programming.', 180),

('Fluent Python', 55.00, 75, '978-0-01-000014-4', '2022-04-05', 'fluent_python.jpg',
 'Clear, concise, and effective programming techniques in idiomatic Python.', 95),

('Database Internals', 62.00, 65, '978-0-01-000015-5', '2021-12-10', 'database_internals.jpg',
 'A deep dive into how distributed database systems and storage engines work.', 110),

('High Performance MySQL', 58.00, 55, '978-0-01-000016-6', '2022-07-20', 'high_perf_mysql.jpg',
 'Optimization, indexing, replication, and scaling for relational database systems.', 75),

('System Design Interview', 42.00, 150, '978-0-01-000017-7', '2022-03-15', 'system_design_interview.jpg',
 'An insider''s guide to passing large scale distributed systems design interviews.', 350),

('Designing Data-Intensive Applications', 50.00, 180, '978-0-01-000018-8', '2020-05-01', 'ddia.jpg',
 'The big ideas behind reliable, scalable, and maintainable systems architecture.', 500),

('Refactoring: Improving the Design of Existing Code', 47.50, 95, '978-0-01-000019-9', '2021-10-12', 'refactoring.jpg',
 'A comprehensive guide to code refactoring principles and code smell detection.', 280),

('Domain-Driven Design: Tackling Complexity in the Heart of Software', 55.00, 80, '978-0-01-000020-0', '2020-01-15', 'ddd.jpg',
 'Structuring enterprise applications around ubiquitous language and core domain logic.', 310),

('Site Reliability Engineering', 49.00, 110, '978-0-01-000021-1', '2021-03-01', 'sre.jpg',
 'How modern engineering organizations build and operate massive, fault-tolerant infrastructure.', 260),

('Release It!: Design and Deploy Production-Ready Software', 43.00, 70, '978-0-01-000022-2', '2022-06-25', 'release_it.jpg',
 'Circuit breakers, bulkheads, timeouts, and architectural patterns for resilient production releases.', 190)
ON CONFLICT (isbn) DO UPDATE SET
    title = EXCLUDED.title,
    price = EXCLUDED.price,
    stock = EXCLUDED.stock,
    description = EXCLUDED.description,
    purchase_count = EXCLUDED.purchase_count;

-- 4. Genres Association
INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000001-1' AND g.name IN ('Cloud Computing', 'Software Engineering')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000002-2' AND g.name IN ('Cloud Computing', 'Enterprise')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000003-3' AND g.name IN ('Cloud Computing', 'Distributed Systems')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000004-4' AND g.name IN ('Distributed Systems', 'Software Engineering')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000005-5' AND g.name IN ('Software Engineering', 'System Design')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000006-6' AND g.name IN ('Programming', 'Software Engineering')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000007-7' AND g.name IN ('Software Engineering', 'System Design')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000010-0' AND g.name IN ('Distributed Systems', 'Cloud Computing')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000011-1' AND g.name IN ('Software Engineering', 'Programming')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000012-2' AND g.name IN ('Software Engineering', 'Programming')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000013-3' AND g.name IN ('Programming')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000014-4' AND g.name IN ('Programming')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000015-5' AND g.name IN ('Databases', 'Distributed Systems')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000016-6' AND g.name IN ('Databases')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000017-7' AND g.name IN ('System Design', 'Distributed Systems')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000018-8' AND g.name IN ('Distributed Systems', 'Databases', 'System Design')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000019-9' AND g.name IN ('Software Engineering', 'Programming')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000020-0' AND g.name IN ('Software Engineering', 'System Design')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000021-1' AND g.name IN ('Cloud Computing', 'Distributed Systems')
ON CONFLICT DO NOTHING;

INSERT INTO Book_Genre (book_id, genre_id)
SELECT b.id, g.id FROM Book b, Genre g 
WHERE b.isbn = '978-0-01-000022-2' AND g.name IN ('Distributed Systems', 'Software Engineering')
ON CONFLICT DO NOTHING;

-- 5. Authors Association
INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000001-1' AND a.name = 'Bill Wilder'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000006-6' AND a.name = 'Donald Knuth'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000010-0' AND a.name = 'Sam Newman'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000011-1' AND a.name = 'Robert C. Martin'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000012-2' AND a.name = 'Sandro Mancuso'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000014-4' AND a.name = 'Luciano Ramalho'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000015-5' AND a.name = 'Alex Petrov'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000016-6' AND a.name = 'Baron Schwartz'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000017-7' AND a.name = 'Alex Xu'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000018-8' AND a.name = 'Martin Kleppmann'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000019-9' AND a.name = 'Martin Fowler'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000020-0' AND a.name = 'Eric Evans'
ON CONFLICT DO NOTHING;

INSERT INTO Book_Author (book_id, author_id)
SELECT b.id, a.id FROM Book b, Author a
WHERE b.isbn = '978-0-01-000022-2' AND a.name = 'Michael T. Nygard'
ON CONFLICT DO NOTHING;
