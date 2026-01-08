.PHONY: clean build package test test-unit test-integration all help

# Default target
all: package

help:
	@echo "Available targets:"
	@echo "  clean            - Remove build artifacts"
	@echo "  build            - Compile source code"
	@echo "  package          - Build plugin JAR with dependencies"
	@echo "  test             - Run all tests"
	@echo "  test-unit        - Run unit tests only"
	@echo "  test-integration - Run integration tests only"
	@echo "  all              - Same as package (default)"

clean:
	mvn clean

build:
	mvn compile

package:
	mvn package -DskipTests

test: package
	mvn test

test-unit: package
	mvn test -Dtest='!*IT'

test-integration: package
	mvn test -Dtest='*IT'
