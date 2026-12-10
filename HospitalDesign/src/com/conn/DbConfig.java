package com.conn;

/**
 * Database settings for the legacy JSP application.
 * Values come from environment variables (or -D system properties), never from source code.
 *
 *   HMS_DB_URL      default jdbc:mysql://localhost:3306/hmt
 *   HMS_DB_USER     default root
 *   HMS_DB_PASSWORD no default; set it before you start the server
 */
public final class DbConfig {

	private DbConfig() {
	}

	private static String read(String name, String fallback) {
		String value = System.getProperty(name);
		if (value == null || value.isEmpty()) {
			value = System.getenv(name);
		}
		return (value == null || value.isEmpty()) ? fallback : value;
	}

	public static String url() {
		return read("HMS_DB_URL", "jdbc:mysql://localhost:3306/hmt");
	}

	public static String user() {
		return read("HMS_DB_USER", "root");
	}

	public static String password() {
		return read("HMS_DB_PASSWORD", "");
	}
}
