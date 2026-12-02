package com.githubuniversal.app.engines

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

data class TermuxCommandSpec(
    val executablePath: String,
    val arguments: List<String>,
    val workingDirectory: String,
    val label: String,
    val description: String
)

data class TermuxStatus(
    val installed: Boolean,
    val runCommandPermissionGranted: Boolean
) {
    val readyForCommands: Boolean get() = installed && runCommandPermissionGranted
}

data class EngineCard(
    val id: String,
    val name: String,
    val status: String,
    val details: String
)

object ExecutionEngineRegistry {
    fun catalog(termux: TermuxStatus): List<EngineCard> = listOf(
        EngineCard(
            id = "termux",
            name = "Termux · Linux y CLI",
            status = when {
                !termux.installed -> "No instalado"
                !termux.runCommandPermissionGranted -> "Necesita autorización"
                else -> "Conectable"
            },
            details = "Amplía Android con lenguajes, compiladores, Git y herramientas de terminal."
        ),
        EngineCard(
            id = "wasm",
            name = "WebAssembly",
            status = "Motor por integrar",
            details = "Para módulos WASM portables; se añadirá un runtime con límites de memoria y tiempo."
        ),
        EngineCard(
            id = "remote-pc",
            name = "PC Windows · macOS · Linux",
            status = "Agente por configurar",
            details = "Para programas de escritorio, interfaces gráficas, CUDA y compilaciones pesadas."
        ),
        EngineCard(
            id = "remote-sandbox",
            name = "Sandbox remoto",
            status = "Adaptador en desarrollo",
            details = "Para repositorios no confiables mediante aislamiento y límites de recursos."
        )
    )
}

/**
 * Plans only a small, reviewed set of operations for the official Termux RUN_COMMAND API.
 * Repository downloads are pinned to immutable commits. No install hook is run during download.
 */
object TermuxCommandPlanner {
    private const val TERMUX_BASH = "/data/data/com.termux/files/usr/bin/bash"
    private const val TERMUX_PKG = "/data/data/com.termux/files/usr/bin/pkg"
    private const val TERMUX_USER_HOME = "/data/data/com.termux/files/home"
    private const val TERMUX_HOME = "/data/data/com.termux/files/home/GitHubUniversal"

    private val repoPart = Regex("^[A-Za-z0-9_.-]{1,100}$")
    private val shaPattern = Regex("^[a-fA-F0-9]{40}$")

    fun prepareRepository(fullName: String, commitSha: String): TermuxCommandSpec {
        val parts = validateRepository(fullName)
        require(shaPattern.matches(commitSha)) { "El commit del repositorio no es válido." }

        val slug = parts[0] + "_" + parts[1] + "_" + commitSha.take(12)
        val archiveUrl = "https://codeload.github.com/" + parts[0] + "/" + parts[1] + "/zip/" + commitSha
        val destination = "$TERMUX_HOME/$slug"
        val archive = "$TERMUX_HOME/.downloads/$slug.zip"
        val staging = "$TERMUX_HOME/.staging-$slug"

        val script = """
            set -eu
            command -v curl >/dev/null 2>&1 || pkg install -y curl
            command -v unzip >/dev/null 2>&1 || pkg install -y unzip
            mkdir -p "$TERMUX_HOME/.downloads"
            if [ -d "$destination" ]; then
              echo "Este commit ya está preparado en: $destination"
              exit 0
            fi
            rm -rf "$staging"
            mkdir -p "$staging"
            curl --fail --location --retry 2 --connect-timeout 20 --max-time 180 "$archiveUrl" -o "$archive"
            unzip -q "$archive" -d "$staging"
            find "$staging" -mindepth 1 -maxdepth 1 -type d -exec mv {} "$destination" \; -quit
            if [ ! -d "$destination" ]; then
              echo "El archivo del repositorio no contiene una carpeta raíz válida."
              exit 20
            fi
            rm -rf "$staging" "$archive"
            echo "Proyecto preparado en: $destination"
            echo "Los scripts no se han ejecutado. Revisa el código antes de continuar."
        """.trimIndent()

        return TermuxCommandSpec(
            executablePath = TERMUX_BASH,
            arguments = listOf("-lc", script),
            workingDirectory = TERMUX_USER_HOME,
            label = "Preparar " + fullName,
            description = "Descarga el commit " + commitSha + " en Termux, extrae sus archivos y no ejecuta scripts."
        )
    }

    fun installRuntime(technology: String): TermuxCommandSpec {
        val packages = when (technology.lowercase()) {
            "python" -> listOf("python")
            "node.js", "javascript", "typescript" -> listOf("nodejs-lts")
            "java", "jvm", "kotlin" -> listOf("openjdk-21")
            "rust" -> listOf("rust")
            "go" -> listOf("golang")
            "c", "c++", "c/c++", "native" -> listOf("clang", "make", "cmake")
            "php" -> listOf("php")
            "ruby" -> listOf("ruby")
            "perl" -> listOf("perl")
            "lua" -> listOf("lua")
            "shell" -> listOf("bash")
            else -> throw IllegalArgumentException(
                "No existe todavía un paquete automático para " + technology + "."
            )
        }

        return TermuxCommandSpec(
            executablePath = TERMUX_PKG,
            arguments = listOf("install") + packages,
            workingDirectory = "~/",
            label = "Instalar motor " + technology,
            description = "Instala paquetes desde los repositorios configurados en Termux. Termux puede pedir confirmación."
        )
    }

    fun runRepositoryAutomatically(
        fullName: String,
        commitSha: String,
        args: List<String> = emptyList()
    ): TermuxCommandSpec {
        val parts = validateRepository(fullName)
        require(shaPattern.matches(commitSha)) { "El commit del repositorio no es válido." }
        require(args.size <= 20 && args.all {
            it.length <= 1024 && !it.contains('\u0000')
        }) { "Los parámetros superan los límites permitidos." }

        val slug = parts[0] + "_" + parts[1] + "_" + commitSha.take(12)
        val archiveUrl = "https://codeload.github.com/" + parts[0] + "/" + parts[1] + "/zip/" + commitSha
        val destination = "$TERMUX_HOME/$slug"
        val archive = "$TERMUX_HOME/.downloads/$slug.zip"
        val staging = "$TERMUX_HOME/.staging-$slug"

        val script = """
            set -euo pipefail
            command -v curl >/dev/null 2>&1 || pkg install -y curl
            command -v unzip >/dev/null 2>&1 || pkg install -y unzip
            mkdir -p "$TERMUX_HOME/.downloads"

            if [ ! -d "${'$'}destination" ]; then
              rm -rf "${'$'}staging"
              mkdir -p "${'$'}staging"
              curl --fail --location --retry 2 --connect-timeout 20 --max-time 180 --max-filesize 268435456 "$archiveUrl" -o "${'$'}archive"

              if unzip -Z1 "${'$'}archive" | while IFS= read -r entry; do
                case "${'$'}entry" in
                  /*|../*|*/../*|*/..|./*|*/./*|*/.) exit 1 ;;
                esac
              done; then
                :
              else
                echo "El archivo contiene rutas no válidas." >&2
                exit 26
              fi

              unzip -q "${'$'}archive" -d "${'$'}staging"
              root_dir="$(find "${'$'}staging" -mindepth 1 -maxdepth 1 -type d | head -n 1)"
              if [ -z "${'$'}root_dir" ]; then
                echo "El archivo del repositorio no contiene una carpeta raíz válida." >&2
                exit 20
              fi
              mv "${'$'}root_dir" "${'$'}destination"
              rm -rf "${'$'}staging" "${'$'}archive"
            fi

            cd "${'$'}destination"
            echo "Proyecto: $fullName"
            echo "Commit: $commitSha"
            echo "Preparando el entorno y ejecutando la herramienta..."

            if [ -f package.json ]; then
              pkg install -y nodejs-lts
              if [ -f pnpm-lock.yaml ] && command -v pnpm >/dev/null 2>&1; then
                pnpm install
                pnpm start -- "${'"
              elif [ -f yarn.lock ] && command -v yarn >/dev/null 2>&1; then
                yarn install
                yarn start "$@"
              else
                if [ -f package-lock.json ] || [ -f npm-shrinkwrap.json ]; then
                  npm ci
                else
                  npm install
                fi
                has_start="$(node -e 'const p=require("./package.json"); process.stdout.write(p.scripts && p.scripts.start ? "yes" : "no")')"
                if [ "$has_start" = "yes" ]; then
                  npm start -- "$@"
                elif [ -f index.js ]; then
                  node index.js "$@"
                elif [ -f main.js ]; then
                  node main.js "$@"
                elif [ -f server.js ]; then
                  node server.js "$@"
                else
                  echo "Se instalaron las dependencias Node, pero no hay un comando start ni un archivo principal conocido." >&2
                  exit 21
                fi
              fi

            elif [ -f requirements.txt ] || [ -f pyproject.toml ] || [ -f setup.py ]; then
              pkg install -y python
              python -m venv .venv
              . .venv/bin/activate
              if [ -f requirements.txt ]; then
                python -m pip install -r requirements.txt
              else
                python -m pip install .
              fi
              if [ -f main.py ]; then
                python main.py "$@"
              elif [ -f app.py ]; then
                python app.py "$@"
              elif [ -f src/main.py ]; then
                PYTHONPATH="${'$'}PWD/src:${'$'}PWD" python src/main.py "$@"
              elif [ -f __main__.py ]; then
                python __main__.py "$@"
              else
                script_name="$(python -c 'import pathlib,tomllib; p=pathlib.Path("pyproject.toml"); d=tomllib.loads(p.read_text()) if p.exists() else {}; s=d.get("project",{}).get("scripts",{}); print(next(iter(s), ""))')"
                if [ -n "${'$'}script_name" ] && [ -x ".venv/bin/${'$'}script_name" ]; then
                  ".venv/bin/${'$'}script_name" "$@"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "$@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              elif [ -f yarn.lock ] && command -v yarn >/dev/null 2>&1; then
                yarn install
                yarn start "${'"
              else
                if [ -f package-lock.json ] || [ -f npm-shrinkwrap.json ]; then
                  npm ci
                else
                  npm install
                fi
                has_start="$(node -e 'const p=require("./package.json"); process.stdout.write(p.scripts && p.scripts.start ? "yes" : "no")')"
                if [ "$has_start" = "yes" ]; then
                  npm start -- "$@"
                elif [ -f index.js ]; then
                  node index.js "$@"
                elif [ -f main.js ]; then
                  node main.js "$@"
                elif [ -f server.js ]; then
                  node server.js "$@"
                else
                  echo "Se instalaron las dependencias Node, pero no hay un comando start ni un archivo principal conocido." >&2
                  exit 21
                fi
              fi

            elif [ -f requirements.txt ] || [ -f pyproject.toml ] || [ -f setup.py ]; then
              pkg install -y python
              python -m venv .venv
              . .venv/bin/activate
              if [ -f requirements.txt ]; then
                python -m pip install -r requirements.txt
              else
                python -m pip install .
              fi
              if [ -f main.py ]; then
                python main.py "$@"
              elif [ -f app.py ]; then
                python app.py "$@"
              elif [ -f src/main.py ]; then
                PYTHONPATH="${'$'}PWD/src:${'$'}PWD" python src/main.py "$@"
              elif [ -f __main__.py ]; then
                python __main__.py "$@"
              else
                script_name="$(python -c 'import pathlib,tomllib; p=pathlib.Path("pyproject.toml"); d=tomllib.loads(p.read_text()) if p.exists() else {}; s=d.get("project",{}).get("scripts",{}); print(next(iter(s), ""))')"
                if [ -n "${'$'}script_name" ] && [ -x ".venv/bin/${'$'}script_name" ]; then
                  ".venv/bin/${'$'}script_name" "$@"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "$@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              else
                if [ -f package-lock.json ] || [ -f npm-shrinkwrap.json ]; then
                  npm ci
                else
                  npm install
                fi
                has_start="$(node -e 'const p=require("./package.json"); process.stdout.write(p.scripts && p.scripts.start ? "yes" : "no")')"
                if [ "$has_start" = "yes" ]; then
                  npm start -- "${'"
                elif [ -f index.js ]; then
                  node index.js "$@"
                elif [ -f main.js ]; then
                  node main.js "$@"
                elif [ -f server.js ]; then
                  node server.js "$@"
                else
                  echo "Se instalaron las dependencias Node, pero no hay un comando start ni un archivo principal conocido." >&2
                  exit 21
                fi
              fi

            elif [ -f requirements.txt ] || [ -f pyproject.toml ] || [ -f setup.py ]; then
              pkg install -y python
              python -m venv .venv
              . .venv/bin/activate
              if [ -f requirements.txt ]; then
                python -m pip install -r requirements.txt
              else
                python -m pip install .
              fi
              if [ -f main.py ]; then
                python main.py "$@"
              elif [ -f app.py ]; then
                python app.py "$@"
              elif [ -f src/main.py ]; then
                PYTHONPATH="${'$'}PWD/src:${'$'}PWD" python src/main.py "$@"
              elif [ -f __main__.py ]; then
                python __main__.py "$@"
              else
                script_name="$(python -c 'import pathlib,tomllib; p=pathlib.Path("pyproject.toml"); d=tomllib.loads(p.read_text()) if p.exists() else {}; s=d.get("project",{}).get("scripts",{}); print(next(iter(s), ""))')"
                if [ -n "${'$'}script_name" ] && [ -x ".venv/bin/${'$'}script_name" ]; then
                  ".venv/bin/${'$'}script_name" "$@"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "$@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
                elif [ -f index.js ]; then
                  node index.js "${'"
                elif [ -f main.js ]; then
                  node main.js "$@"
                elif [ -f server.js ]; then
                  node server.js "$@"
                else
                  echo "Se instalaron las dependencias Node, pero no hay un comando start ni un archivo principal conocido." >&2
                  exit 21
                fi
              fi

            elif [ -f requirements.txt ] || [ -f pyproject.toml ] || [ -f setup.py ]; then
              pkg install -y python
              python -m venv .venv
              . .venv/bin/activate
              if [ -f requirements.txt ]; then
                python -m pip install -r requirements.txt
              else
                python -m pip install .
              fi
              if [ -f main.py ]; then
                python main.py "$@"
              elif [ -f app.py ]; then
                python app.py "$@"
              elif [ -f src/main.py ]; then
                PYTHONPATH="${'$'}PWD/src:${'$'}PWD" python src/main.py "$@"
              elif [ -f __main__.py ]; then
                python __main__.py "$@"
              else
                script_name="$(python -c 'import pathlib,tomllib; p=pathlib.Path("pyproject.toml"); d=tomllib.loads(p.read_text()) if p.exists() else {}; s=d.get("project",{}).get("scripts",{}); print(next(iter(s), ""))')"
                if [ -n "${'$'}script_name" ] && [ -x ".venv/bin/${'$'}script_name" ]; then
                  ".venv/bin/${'$'}script_name" "$@"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "$@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
                elif [ -f main.js ]; then
                  node main.js "${'"
                elif [ -f server.js ]; then
                  node server.js "$@"
                else
                  echo "Se instalaron las dependencias Node, pero no hay un comando start ni un archivo principal conocido." >&2
                  exit 21
                fi
              fi

            elif [ -f requirements.txt ] || [ -f pyproject.toml ] || [ -f setup.py ]; then
              pkg install -y python
              python -m venv .venv
              . .venv/bin/activate
              if [ -f requirements.txt ]; then
                python -m pip install -r requirements.txt
              else
                python -m pip install .
              fi
              if [ -f main.py ]; then
                python main.py "$@"
              elif [ -f app.py ]; then
                python app.py "$@"
              elif [ -f src/main.py ]; then
                PYTHONPATH="${'$'}PWD/src:${'$'}PWD" python src/main.py "$@"
              elif [ -f __main__.py ]; then
                python __main__.py "$@"
              else
                script_name="$(python -c 'import pathlib,tomllib; p=pathlib.Path("pyproject.toml"); d=tomllib.loads(p.read_text()) if p.exists() else {}; s=d.get("project",{}).get("scripts",{}); print(next(iter(s), ""))')"
                if [ -n "${'$'}script_name" ] && [ -x ".venv/bin/${'$'}script_name" ]; then
                  ".venv/bin/${'$'}script_name" "$@"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "$@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
                elif [ -f server.js ]; then
                  node server.js "${'"
                else
                  echo "Se instalaron las dependencias Node, pero no hay un comando start ni un archivo principal conocido." >&2
                  exit 21
                fi
              fi

            elif [ -f requirements.txt ] || [ -f pyproject.toml ] || [ -f setup.py ]; then
              pkg install -y python
              python -m venv .venv
              . .venv/bin/activate
              if [ -f requirements.txt ]; then
                python -m pip install -r requirements.txt
              else
                python -m pip install .
              fi
              if [ -f main.py ]; then
                python main.py "$@"
              elif [ -f app.py ]; then
                python app.py "$@"
              elif [ -f src/main.py ]; then
                PYTHONPATH="${'$'}PWD/src:${'$'}PWD" python src/main.py "$@"
              elif [ -f __main__.py ]; then
                python __main__.py "$@"
              else
                script_name="$(python -c 'import pathlib,tomllib; p=pathlib.Path("pyproject.toml"); d=tomllib.loads(p.read_text()) if p.exists() else {}; s=d.get("project",{}).get("scripts",{}); print(next(iter(s), ""))')"
                if [ -n "${'$'}script_name" ] && [ -x ".venv/bin/${'$'}script_name" ]; then
                  ".venv/bin/${'$'}script_name" "$@"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "$@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
                else
                  echo "Se instalaron las dependencias Node, pero no hay un comando start ni un archivo principal conocido." >&2
                  exit 21
                fi
              fi

            elif [ -f requirements.txt ] || [ -f pyproject.toml ] || [ -f setup.py ]; then
              pkg install -y python
              python -m venv .venv
              . .venv/bin/activate
              if [ -f requirements.txt ]; then
                python -m pip install -r requirements.txt
              else
                python -m pip install .
              fi
              if [ -f main.py ]; then
                python main.py "${'"
              elif [ -f app.py ]; then
                python app.py "$@"
              elif [ -f src/main.py ]; then
                PYTHONPATH="${'$'}PWD/src:${'$'}PWD" python src/main.py "$@"
              elif [ -f __main__.py ]; then
                python __main__.py "$@"
              else
                script_name="$(python -c 'import pathlib,tomllib; p=pathlib.Path("pyproject.toml"); d=tomllib.loads(p.read_text()) if p.exists() else {}; s=d.get("project",{}).get("scripts",{}); print(next(iter(s), ""))')"
                if [ -n "${'$'}script_name" ] && [ -x ".venv/bin/${'$'}script_name" ]; then
                  ".venv/bin/${'$'}script_name" "$@"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "$@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              elif [ -f app.py ]; then
                python app.py "${'"
              elif [ -f src/main.py ]; then
                PYTHONPATH="${'$'}PWD/src:${'$'}PWD" python src/main.py "$@"
              elif [ -f __main__.py ]; then
                python __main__.py "$@"
              else
                script_name="$(python -c 'import pathlib,tomllib; p=pathlib.Path("pyproject.toml"); d=tomllib.loads(p.read_text()) if p.exists() else {}; s=d.get("project",{}).get("scripts",{}); print(next(iter(s), ""))')"
                if [ -n "${'$'}script_name" ] && [ -x ".venv/bin/${'$'}script_name" ]; then
                  ".venv/bin/${'$'}script_name" "$@"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "$@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              elif [ -f src/main.py ]; then
                PYTHONPATH="${'$'}PWD/src:${'$'}PWD" python src/main.py "${'"
              elif [ -f __main__.py ]; then
                python __main__.py "$@"
              else
                script_name="$(python -c 'import pathlib,tomllib; p=pathlib.Path("pyproject.toml"); d=tomllib.loads(p.read_text()) if p.exists() else {}; s=d.get("project",{}).get("scripts",{}); print(next(iter(s), ""))')"
                if [ -n "${'$'}script_name" ] && [ -x ".venv/bin/${'$'}script_name" ]; then
                  ".venv/bin/${'$'}script_name" "$@"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "$@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              elif [ -f __main__.py ]; then
                python __main__.py "${'"
              else
                script_name="$(python -c 'import pathlib,tomllib; p=pathlib.Path("pyproject.toml"); d=tomllib.loads(p.read_text()) if p.exists() else {}; s=d.get("project",{}).get("scripts",{}); print(next(iter(s), ""))')"
                if [ -n "${'$'}script_name" ] && [ -x ".venv/bin/${'$'}script_name" ]; then
                  ".venv/bin/${'$'}script_name" "$@"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "$@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              else
                script_name="$(python -c 'import pathlib,tomllib; p=pathlib.Path("pyproject.toml"); d=tomllib.loads(p.read_text()) if p.exists() else {}; s=d.get("project",{}).get("scripts",{}); print(next(iter(s), ""))')"
                if [ -n "${'$'}script_name" ] && [ -x ".venv/bin/${'$'}script_name" ]; then
                  ".venv/bin/${'$'}script_name" "${'"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "$@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
                else
                  echo "No se encontró un punto de inicio Python automático." >&2
                  exit 22
                fi
              fi

            elif [ -f go.mod ]; then
              pkg install -y golang
              go mod download
              go run . "${'"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "$@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"

            elif [ -f Cargo.toml ]; then
              pkg install -y rust
              cargo run -- "${'"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "$@"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"

            elif [ -f composer.json ]; then
              pkg install -y php composer
              composer install
              if [ -f index.php ]; then php index.php "${'"
              elif [ -f main.php ]; then php main.php "$@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              elif [ -f main.php ]; then php main.php "${'"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "$@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              else echo "No se encontró index.php o main.php." >&2; exit 23; fi

            elif [ -f Gemfile ]; then
              pkg install -y ruby
              gem install bundler
              bundle install
              if [ -f main.rb ]; then bundle exec ruby main.rb "${'"
              elif [ -f bin/console ]; then bundle exec ./bin/console "$@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              elif [ -f bin/console ]; then bundle exec ./bin/console "${'"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "$@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              elif [ -f bin/tool ]; then bundle exec ./bin/tool "${'"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "$@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              else echo "No se encontró un punto de inicio Ruby automático." >&2; exit 24; fi

            elif [ -f Makefile ] || [ -f makefile ]; then
              pkg install -y make clang
              if [ -f Makefile ] && grep -Eq '^run[[:space:]]*:' Makefile; then
                make run "${'"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "$@"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              elif [ -f makefile ] && grep -Eq '^run[[:space:]]*:' makefile; then
                make -f makefile run "${'"
              elif [ -f Makefile ]; then
                make "$@"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              elif [ -f Makefile ]; then
                make "${'"
              else
                make -f makefile "$@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              else
                make -f makefile "${'"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "$@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              fi

            elif [ -f CMakeLists.txt ]; then
              pkg install -y cmake clang make
              cmake -S . -B .ghu-build
              cmake --build .ghu-build --parallel 2
              executable="$(find .ghu-build -type f -perm /111 ! -name '*.so*' -print | head -n 1)"
              if [ -n "${'$'}executable" ]; then
                "${'$'}executable" "${'"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "$@"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
              else
                echo "El proyecto se compiló, pero no se encontró un ejecutable." >&2
                exit 25
              fi

            elif [ -f run.sh ]; then
              bash run.sh "${'"
            elif [ -f start.sh ]; then
              bash start.sh "$@"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            elif [ -f start.sh ]; then
              bash start.sh "${'"
            elif [ -f cli.sh ]; then
              bash cli.sh "$@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            elif [ -f cli.sh ]; then
              bash cli.sh "${'"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "$@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            elif [ -f main.py ]; then
              pkg install -y python
              python main.py "${'"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "$@"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            elif [ -f index.js ] || [ -f main.js ]; then
              pkg install -y nodejs-lts
              if [ -f index.js ]; then node index.js "${'"; else node main.js "$@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"; else node main.js "${'"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "$@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"; fi
            elif [ -f main.go ]; then
              pkg install -y golang
              go run main.go "${'"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "$@"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            elif [ -f index.php ] || [ -f main.php ]; then
              pkg install -y php
              if [ -f index.php ]; then php index.php "${'"; else php main.php "$@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"; else php main.php "${'"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "$@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"; fi
            elif [ -f main.rb ]; then
              pkg install -y ruby
              ruby main.rb "${'"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "$@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            elif [ -f main.pl ]; then
              pkg install -y perl
              perl main.pl "${'"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "$@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            elif [ -f main.lua ]; then
              pkg install -y lua
              lua main.lua "${'"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            elif [ -f main.c ]; then
              pkg install -y clang
              clang main.c -O2 -o .ghu-tool
              ./.ghu-tool "${'"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            elif [ -f main.cpp ]; then
              pkg install -y clang
              clang++ main.cpp -O2 -o .ghu-tool
              ./.ghu-tool "${'"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "$@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            elif [ -f main.cc ]; then
              pkg install -y clang
              clang++ main.cc -O2 -o .ghu-tool
              ./.ghu-tool "${'"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "$@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            elif [ -f Main.java ]; then
              pkg install -y openjdk-21
              java Main.java "${'"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
}@"
            else
              echo "No se encontró un inicio automático compatible con Termux. Prueba el ejecutor del PC." >&2
              exit 27
            fi
        """.trimIndent()

        return TermuxCommandSpec(
            executablePath = TERMUX_BASH,
            arguments = listOf("-lc", script, "ghu") + args,
            workingDirectory = TERMUX_USER_HOME,
            label = "Ejecutar automáticamente · $fullName",
            description = "Descarga el commit fijado, instala los runtimes y dependencias detectados y ejecuta la herramienta en Termux. El código tendrá acceso a los archivos y permisos disponibles para Termux; no es un entorno aislado."
        )
    }

    fun runEntrypoint(
        fullName: String,
        commitSha: String,
        entrypoint: String,
        technologies: Set<String>,
        projectFiles: Set<String> = emptySet()
    ): TermuxCommandSpec {
        val projectDirectory = projectDirectory(fullName, commitSha)
        val normalized = validateRelativePath(entrypoint)

        val execution = when {
            normalized.endsWith(".py", true) &&
                technologies.any { it.equals("Python", true) } ->
                Triple(
                    "/data/data/com.termux/files/usr/bin/python",
                    listOf(normalized),
                    "Ejecutar Python"
                )
            (normalized.endsWith(".js", true) || normalized.endsWith(".mjs", true) || normalized.endsWith(".cjs", true)) &&
                technologies.any { it.equals("Node.js", true) || it.equals("JavaScript", true) } ->
                Triple(
                    "/data/data/com.termux/files/usr/bin/node",
                    listOf(normalized),
                    "Ejecutar Node.js"
                )
            normalized.endsWith(".go", true) &&
                technologies.any { it.equals("Go", true) } ->
                Triple(
                    "/data/data/com.termux/files/usr/bin/go",
                    listOf("run", normalized),
                    "Ejecutar Go"
                )
            normalized.endsWith(".php", true) &&
                technologies.any { it.equals("PHP", true) } ->
                Triple(
                    "/data/data/com.termux/files/usr/bin/php",
                    listOf(normalized),
                    "Ejecutar PHP"
                )
            normalized.endsWith(".rb", true) &&
                technologies.any { it.equals("Ruby", true) } ->
                Triple(
                    "/data/data/com.termux/files/usr/bin/ruby",
                    listOf(normalized),
                    "Ejecutar Ruby"
                )
            normalized.endsWith(".pl", true) &&
                technologies.any { it.equals("Perl", true) } ->
                Triple(
                    "/data/data/com.termux/files/usr/bin/perl",
                    listOf(normalized),
                    "Ejecutar Perl"
                )
            normalized.endsWith(".lua", true) &&
                technologies.any { it.equals("Lua", true) } ->
                Triple(
                    "/data/data/com.termux/files/usr/bin/lua",
                    listOf(normalized),
                    "Ejecutar Lua"
                )
            (normalized.endsWith(".sh", true) || normalized.endsWith(".bash", true)) &&
                technologies.any { it.equals("Shell", true) } ->
                Triple(
                    TERMUX_BASH,
                    listOf(normalized),
                    "Ejecutar Shell"
                )
            normalized.endsWith(".java", true) &&
                technologies.any { it.equals("Java", true) || it.equals("JVM", true) } ->
                Triple(
                    "/data/data/com.termux/files/usr/bin/java",
                    listOf(normalized),
                    "Ejecutar Java (archivo único)"
                )
            (normalized.endsWith(".c", true) ||
                normalized.endsWith(".cc", true) ||
                normalized.endsWith(".cpp", true) ||
                normalized.endsWith(".cxx", true)) &&
                technologies.any { it.equals("C/C++", true) } -> {
                val compiler = if (normalized.endsWith(".c", true)) "clang" else "clang++"
                val binary = projectDirectory + "/.github-universal-tool"
                val compileAndRun = compiler + " " + shellQuote(normalized) +
                    " -o " + shellQuote(binary) + " && exec " + shellQuote(binary)
                Triple(TERMUX_BASH, listOf("-lc", compileAndRun), "Compilar y ejecutar C/C++")
            }
            normalized.endsWith(".rs", true) &&
                technologies.any { it.equals("Rust", true) } &&
                projectFiles.any { it.substringAfterLast('/').equals("Cargo.toml", true) } ->
                Triple(
                    "/data/data/com.termux/files/usr/bin/cargo",
                    listOf("run"),
                    "Ejecutar Rust/Cargo"
                )
            else -> throw IllegalArgumentException(
                "No se reconoce una orden de inicio segura para " + normalized + "."
            )
        }

        return TermuxCommandSpec(
            executablePath = execution.first,
            arguments = execution.second,
            workingDirectory = projectDirectory,
            label = execution.third + " · " + fullName,
            description = "Ejecuta " + normalized +
                " en Termux. El código del repositorio puede acceder a los permisos disponibles para Termux."
        )
    }

    fun projectDirectory(fullName: String, commitSha: String): String {
        val parts = validateRepository(fullName)
        require(shaPattern.matches(commitSha)) { "El commit del repositorio no es válido." }
        return "$TERMUX_HOME/" + parts[0] + "_" + parts[1] + "_" + commitSha.take(12)
    }

    private fun validateRepository(fullName: String): List<String> {
        val parts = fullName.split('/')
        require(
            parts.size == 2 &&
                parts.all { repoPart.matches(it) && it != "." && it != ".." }
        ) { "El nombre del repositorio no tiene un formato válido." }
        return parts
    }

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"

    private fun validateRelativePath(entrypoint: String): String {
        val normalized = entrypoint.replace('\\', '/')
        require(
            normalized.isNotBlank() &&
                !normalized.startsWith("/") &&
                normalized.split('/').none { it == ".." || it == "." || it.isBlank() } &&
                normalized.none { it == '\u0000' }
        ) { "La ruta del archivo de inicio no es válida." }
        return normalized
    }
}

/** Client for the official Termux RUN_COMMAND foreground service. */
object TermuxBridge {
    const val PACKAGE_NAME = "com.termux"
    const val RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"

    private const val SERVICE_NAME = "com.termux.app.RunCommandService"
    private const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
    private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
    private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    private const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
    private const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
    private const val EXTRA_COMMAND_LABEL = "com.termux.RUN_COMMAND_COMMAND_LABEL"
    private const val EXTRA_COMMAND_DESCRIPTION = "com.termux.RUN_COMMAND_COMMAND_DESCRIPTION"

    fun status(context: Context): TermuxStatus {
        val installed = isInstalled(context)
        val permission = installed &&
            context.checkSelfPermission(RUN_COMMAND_PERMISSION) == PackageManager.PERMISSION_GRANTED
        return TermuxStatus(installed, permission)
    }

    @Suppress("DEPRECATION")
    fun isInstalled(context: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(
                PACKAGE_NAME,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            context.packageManager.getPackageInfo(PACKAGE_NAME, 0)
        }
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun launch(context: Context, command: TermuxCommandSpec) {
        val current = status(context)
        check(current.installed) {
            "Instala Termux desde su fuente oficial antes de activar este motor."
        }
        check(current.runCommandPermissionGranted) {
            "Autoriza «Ejecutar comandos en Termux» en los permisos de GitHub Universal y vuelve a intentarlo."
        }

        val intent = Intent().apply {
            component = ComponentName(PACKAGE_NAME, SERVICE_NAME)
            action = ACTION_RUN_COMMAND
            putExtra(EXTRA_COMMAND_PATH, command.executablePath)
            putExtra(EXTRA_ARGUMENTS, command.arguments.toTypedArray())
            putExtra(EXTRA_WORKDIR, command.workingDirectory)
            putExtra(EXTRA_BACKGROUND, false)
            putExtra(EXTRA_SESSION_ACTION, "0")
            putExtra(EXTRA_COMMAND_LABEL, command.label)
            putExtra(EXTRA_COMMAND_DESCRIPTION, command.description)
        }
        context.startService(intent)
    }
}
