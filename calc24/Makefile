.PHONY: all clean test fmt vet golden

BINARY=calc24
GOLDEN_OUT?=../calc24_app/app/src/main/assets/solutions.txt

all: $(BINARY)

$(BINARY): main.go golden.go
	go build -ldflags "-X main.version=$$(git describe --tags --abbrev=0 2>/dev/null || echo dev) -X main.commit=$$(git rev-parse --short HEAD 2>/dev/null || echo unknown) -X main.buildTime=$$(date -u +'%Y-%m-%dT%H:%M:%SZ') -X main.tag=$$(git describe --tags --exact-match HEAD 2>/dev/null || echo none)" -o $(BINARY) .

test:
	go test ./...

fmt:
	gofmt -l -w main.go golden.go main_test.go golden_test.go

vet:
	go vet ./...

# Regenerate the answer table bundled into the Android app (calc24_app).
golden:
	@mkdir -p $(dir $(GOLDEN_OUT))
	go run . -golden $(GOLDEN_OUT)

clean:
	rm -f $(BINARY)
