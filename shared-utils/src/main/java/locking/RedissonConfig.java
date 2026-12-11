package locking;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.time.Duration;

@Configuration
@Profile("!test")
public class RedissonConfig {

	@Value("${spring.data.redis.host:localhost}")
	private String redisHost;

	@Value("${spring.data.redis.port:6379}")
	private int redisPort;

	@Value("${spring.data.redis.password:}")
	private String redisPassword;

	@Value("${spring.data.redis.timeout:3000ms}")
	private Duration timeout;

	@Value("${spring.data.redis.connect-timeout:10000ms}")
	private Duration connectTimeout;

	@Value("${redisson.retry-attempts:3}")
	private int retryAttempts;

	@Value("${redisson.retry-interval-ms:1500}")
	private int retryIntervalMs;

	@Bean(destroyMethod = "shutdown")
	public RedissonClient redissonClient() {
		Config config = new Config();
		String address = "redis://" + redisHost + ":" + redisPort;
		config.useSingleServer()
			.setAddress(address)
			.setConnectionPoolSize(10)
			.setConnectionMinimumIdleSize(5)
			.setConnectTimeout((int) connectTimeout.toMillis())
			.setTimeout((int) timeout.toMillis())
			.setRetryAttempts(retryAttempts)
			.setRetryInterval(retryIntervalMs);

		if (redisPassword != null && !redisPassword.isEmpty()) {
			config.useSingleServer().setPassword(redisPassword);
		}
		return Redisson.create(config);
	}

}
