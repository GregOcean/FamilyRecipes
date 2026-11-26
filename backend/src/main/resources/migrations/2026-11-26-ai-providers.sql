-- Admin-managed AI providers. Secrets are AES-GCM encrypted by the backend;
-- this table never stores plaintext credentials.
CREATE TABLE IF NOT EXISTS ai_provider (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 route VARCHAR(30) NOT NULL,
 name VARCHAR(80) NOT NULL,
 url VARCHAR(500) NOT NULL,
 api_key TEXT NOT NULL,
 model VARCHAR(100) NOT NULL,
 enabled TINYINT(1) NOT NULL DEFAULT 1,
 sort_order INT NOT NULL DEFAULT 0,
 timeout_seconds INT NOT NULL DEFAULT 45,
 max_tokens INT NOT NULL DEFAULT 4096,
 reasoning_effort VARCHAR(20) NOT NULL DEFAULT '',
 thinking_type VARCHAR(20) NOT NULL DEFAULT '',
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
 UNIQUE KEY uk_ai_provider_route_name(route,name),
 INDEX idx_ai_provider_route(route,enabled,sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
