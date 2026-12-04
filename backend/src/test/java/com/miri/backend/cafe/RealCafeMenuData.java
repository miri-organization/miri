package com.miri.backend.cafe;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * 카페·메뉴 실데이터(backend/sql/cafe-menu-data) 테스트용 도구. SQL 파일을 개발자와 같은 방식(컨테이너 안의
 * mysql 클라이언트, --force 없음)으로 실행하고, 원본·매핑 CSV를 읽는다.
 */
final class RealCafeMenuData {

	static final Path DIR = Path.of("sql", "cafe-menu-data");

	static final Path INITIAL_LOAD = DIR.resolve("changes").resolve("0001-initial-load.sql");

	static final Path CUSTOM_OPTIONS = DIR.resolve("changes").resolve("0002-custom-options.sql");

	static final Path SAMPLE = Path.of("sql", "sample-cafe-menu.sql");

	static final Path CHECK = Path.of("sql", "check-cafe-menu.sql");

	private RealCafeMenuData() {
	}

	static ExecResult run(MySQLContainer mysql, Path file) throws IOException, InterruptedException {
		String target = "/tmp/" + file.getFileName();
		mysql.copyFileToContainer(MountableFile.forHostPath(file), target);
		return mysql.execInContainer("sh", "-c", "MYSQL_PWD=" + mysql.getPassword()
				+ " mysql --default-character-set=utf8mb4 -u " + mysql.getUsername() + " "
				+ mysql.getDatabaseName() + " < " + target);
	}

	static ExecResult run(MySQLContainer mysql, String name, String sql) throws IOException, InterruptedException {
		Path file = Files.createTempDirectory("cafe-menu-sql").resolve(name);
		Files.writeString(file, sql, StandardCharsets.UTF_8);
		return run(mysql, file);
	}

	/** 큰따옴표로 감싼 값(쉼표, 줄바꿈, "" 포함)을 처리하는 RFC 4180 CSV. 첫 행은 헤더다. */
	static List<Map<String, String>> readCsv(Path file) throws IOException {
		String text = Files.readString(file, StandardCharsets.UTF_8);
		List<List<String>> records = new ArrayList<>();
		List<String> record = new ArrayList<>();
		StringBuilder field = new StringBuilder();
		boolean quoted = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (quoted) {
				if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
					field.append('"');
					i++;
				}
				else if (c == '"') {
					quoted = false;
				}
				else {
					field.append(c);
				}
			}
			else if (c == '"') {
				quoted = true;
			}
			else if (c == ',') {
				record.add(field.toString());
				field.setLength(0);
			}
			else if (c == '\n' || c == '\r') {
				if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
					i++;
				}
				record.add(field.toString());
				field.setLength(0);
				records.add(record);
				record = new ArrayList<>();
			}
			else {
				field.append(c);
			}
		}
		if (!field.isEmpty() || !record.isEmpty()) {
			record.add(field.toString());
			records.add(record);
		}
		List<String> header = records.getFirst();
		List<Map<String, String>> rows = new ArrayList<>();
		for (List<String> values : records.subList(1, records.size())) {
			if (values.size() != header.size()) {
				throw new IllegalStateException(file + ": 열 수가 헤더와 다르다: " + values);
			}
			Map<String, String> row = new LinkedHashMap<>();
			for (int i = 0; i < header.size(); i++) {
				row.put(header.get(i), values.get(i));
			}
			rows.add(row);
		}
		return rows;
	}

}
