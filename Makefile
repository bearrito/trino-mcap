.PHONY: clean build package test test-unit test-integration pull shell all help

# Maven runs in a container that has the JDK the build needs (see
# maven.compiler.release in pom.xml), so the host only needs Docker and make.
# Use LOCAL=1 to run the host's own mvn instead, e.g. `make test LOCAL=1`.
BUILD_IMAGE ?= maven:3.9-eclipse-temurin-25
M2_DIR ?= $(HOME)/.m2
DOCKER_SOCK ?= /var/run/docker.sock

# Test classes that start containers through Testcontainers
CONTAINER_TESTS = *IT,TestMcapIntegration,TestTrinoDiagnostic
NON_CONTAINER_TESTS = !*IT,!TestMcapIntegration,!TestTrinoDiagnostic

ifdef LOCAL
MVN = mvn
MVN_WITH_DOCKER = mvn
M2_PREREQ =
else
# DOCKER_GID is the group that owns the Docker socket as seen inside the container.
# TEST_NETWORK lets tests reach the ports that sibling containers publish on the host.
ifeq ($(shell uname -s),Darwin)
# Docker Desktop presents the socket as root and provides host.docker.internal
DOCKER_GID = 0
TEST_NETWORK = -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal
else
# Host networking, because host firewalls often block bridge-to-host traffic
DOCKER_GID = $(shell stat -L -c %g $(DOCKER_SOCK))
TEST_NETWORK = --network host -e TESTCONTAINERS_HOST_OVERRIDE=localhost
endif

# The project is mounted at its host path because the tests bind-mount project
# directories into sibling containers, and the Docker daemon resolves host paths.
# Running as the host user keeps target/ and the Maven cache from being root-owned.
# user.home is set explicitly because Java takes it from the image's passwd entry for
# that uid, if there is one, and ignores HOME. Maven would then miss the mounted cache.
DOCKER_RUN = docker run --rm --init \
	--user $(shell id -u):$(shell id -g) \
	-e HOME=/tmp/home \
	-e MAVEN_OPTS=-Duser.home=/tmp/home \
	-v "$(M2_DIR)":/tmp/home/.m2 \
	-e MAVEN_CONFIG=/tmp/home/.m2 \
	-v "$(CURDIR)":"$(CURDIR)" \
	-w "$(CURDIR)"

# Only targets that run container-based tests get access to the Docker daemon
DOCKER_ACCESS = \
	-v $(DOCKER_SOCK):/var/run/docker.sock \
	--group-add $(DOCKER_GID) \
	$(TEST_NETWORK)

MVN = $(DOCKER_RUN) $(BUILD_IMAGE) mvn
MVN_WITH_DOCKER = $(DOCKER_RUN) $(DOCKER_ACCESS) $(BUILD_IMAGE) mvn
M2_PREREQ = $(M2_DIR)
endif

# Default target
all: package

help:
	@echo "Available targets:"
	@echo "  clean            - Remove build artifacts"
	@echo "  build            - Compile source code"
	@echo "  package          - Build plugin JAR with dependencies"
	@echo "  test             - Run all tests"
	@echo "  test-unit        - Run tests that don't need Docker"
	@echo "  test-integration - Run tests that start Trino/MinIO containers"
	@echo "  pull             - Pull the latest build image ($(BUILD_IMAGE))"
	@echo "  shell            - Open a shell in the build container"
	@echo "  all              - Same as package (default)"
	@echo ""
	@echo "Maven runs inside the build image. Add LOCAL=1 to use the host's mvn."

# Create the cache directory ourselves; Docker would create it owned by root
$(M2_DIR):
	mkdir -p "$@"

pull:
	docker pull $(BUILD_IMAGE)

shell: | $(M2_DIR)
	$(DOCKER_RUN) -it $(BUILD_IMAGE) bash

clean: | $(M2_PREREQ)
	$(MVN) clean

build: | $(M2_PREREQ)
	$(MVN) compile

package: | $(M2_PREREQ)
	$(MVN) package -DskipTests

test: package
	$(MVN_WITH_DOCKER) test

test-unit: | $(M2_PREREQ)
	$(MVN) test -Dtest='$(NON_CONTAINER_TESTS)'

test-integration: package
	$(MVN_WITH_DOCKER) test -Dtest='$(CONTAINER_TESTS)'
