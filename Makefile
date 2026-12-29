.PHONY: debug release publish publish-new-identity test
debug:
	python3 scripts/release_workflow.py debug
release:
	python3 scripts/release_workflow.py release
publish:
	python3 scripts/release_workflow.py publish
test:
	./gradlew test
publish-new-identity:
	python3 scripts/release_workflow.py publish --allow-new-signing-identity
