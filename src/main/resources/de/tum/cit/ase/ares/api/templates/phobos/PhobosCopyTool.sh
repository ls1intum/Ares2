#!/bin/bash
# Hands the generated SpecificExercise.cfg to Phobos. Run it in the exercise's folder.
# Phobos accepts complete paths only, so a relative path of the policy starts at that folder here.
set -e  # Exit immediately if a command exits with a non-zero status
set -u  # Treat unset variables as an error
TARGET_DIR="/var/tmp/opt/core"

# Prints why the configuration cannot be handed over and ends the script.
refuse() {
	printf 'PhobosCopyTool.sh: %s\n' "$1" >&2
	exit 1
}

# Prints the real folder the script runs in. The x keeps a line break at the end of its name.
project_folder() {
	pwd -P
	printf 'x'
}

# Whether the lines below a section header are paths.
holds_paths() {
	case "$1" in
	'[read]' | '[execute]' | '[write]' | '[create]' | '[create-symlink]' | '[delete]' | '[restructure]') return 0 ;;
	*) return 1 ;;
	esac
}

# Refuses a path that Phobos would read as another one, or that leads upwards.
require_readable_path() {
	case "$1" in
	*[*?#[]* | *[[:space:]] | *[[:cntrl:]]*)
		refuse "Phobos cannot read the path '$1'. Rename the folder, or run the exercise in another one." ;;
	*/../* | */..)
		refuse "The path '$1' leads upwards with '..'. Write the path without it." ;;
	esac
}

# Prints where a path leads once its links are followed, followed by an x, which keeps a line break
# at the end of a name. The part that does not exist yet stays, without empty steps and single dots.
# A link to nothing fails.
real_path() {
	local existing="$1"
	local missing=""
	local real
	while [ -n "$existing" ] && [ ! -e "$existing" ] && [ ! -L "$existing" ]; do
		case "${existing##*/}" in
		'' | .) ;;
		*) missing="/${existing##*/}$missing" ;;
		esac
		existing="${existing%/*}"
	done
	[ -e "${existing:-/}" ] || return 1
	real="$(readlink -nf -- "${existing:-/}" && printf "x")" || return 1
	real="${real%x}"
	printf '%sx' "${real%/}$missing"
}

# Whether a folder is a path or lies above it. Both have their links followed.
lies_above() {
	case "$2/" in
	"${1%/}"/*) return 0 ;;
	*) return 1 ;;
	esac
}

# Prints a path of the policy as a complete one. A complete path stays as it is.
complete_path() {
	local path="$1"
	local completed
	local real
	case "$path" in
	/*)
		printf '%s\n' "$path"
		return 0
		;;
	esac
	while [ "${path#./}" != "$path" ]; do
		path="${path#./}"
	done
	completed="${PROJECT_DIR%/}/$path"
	if [ "$path" = "." ] || [ -z "$path" ]; then
		completed="$PROJECT_DIR"
	fi
	require_readable_path "$completed"
	real="$(real_path "$completed")" || real="x"
	if ! lies_above "$PROJECT_DIR" "${real%x}"; then
		refuse "The path '$completed' leads out of the project through a link."
	fi
	printf '%s\n' "$completed"
}

# Prints a line of a configuration without its comment and the blanks around it, as Phobos reads it.
without_comment() {
	local line="${1%%#*}"
	line="${line#"${line%%[![:space:]]*}"}"
	printf '%s' "${line%"${line##*[![:space:]]}"}"
}

# Remembers that a section grants its right on a path. Lists of the same length hold the parts.
remember_rule() {
	local real
	real="$(real_path "$2")" || return 0
	RULE_SECTIONS+=("$1")
	RULE_PATHS+=("${real%x}")
}

# Remembers the path rules of one configuration.
remember_rules_of() {
	local section=""
	local line
	local completed
	while IFS= read -r line || [ -n "$line" ]; do
		line="$(without_comment "$line")"
		case "$line" in
		'') continue ;;
		'['*']') section="$line" ;;
		*)
			if holds_paths "$section"; then
				completed="$(complete_path "$line")" || exit 1
				remember_rule "$section" "$completed"
			fi
			;;
		esac
	done <"$1"
}

# Whether a section of one rule grants what another section asks for. [restructure] holds the rights
# to create and to delete as well.
grants() {
	case "$1 $2" in
	"$2 $2" | '[restructure] [create]' | '[restructure] [delete]') return 0 ;;
	*) return 1 ;;
	esac
}

# Whether another rule grants the right of a section on a path already: one of the base
# configuration for the same path or a folder above, or one of the policy for a folder above.
granted_already() {
	local real
	local index
	real="$(real_path "$2")" || return 1
	real="${real%x}"
	for ((index = 0; index < ${#RULE_PATHS[@]}; index++)); do
		if [ "$index" -ge "$BASE_RULES" ] && [ "${RULE_PATHS[$index]}" = "$real" ]; then
			continue
		fi
		if grants "${RULE_SECTIONS[$index]}" "$1" && lies_above "${RULE_PATHS[$index]}" "$real"; then
			return 0
		fi
	done
	return 1
}

# Refuses a link to a folder whose name holds a line break or a tab, which Phobos reads as another one.
require_readable_target() {
	local real
	real="$(real_path "$1")" || return 0
	case "${real%x}" in
	*[[:cntrl:]]*) refuse "Phobos cannot read the name of the folder the path '$1' leads to." ;;
	esac
}

# Prints the entry of a section, unless another rule grants it. Phobos refuses an entry that grants
# only a part of what holds for a folder above.
path_entry() {
	local completed
	completed="$(complete_path "$2")" || exit 1
	require_readable_target "$completed"
	if granted_already "$1" "$completed"; then
		printf 'Left out of %s, since another rule grants it already: %s\n' "$1" "$completed" >&2
		return 0
	fi
	printf '%s\n' "$completed"
}

# Prints the configuration with complete paths.
complete_configuration() {
	local section=""
	local line
	while IFS= read -r line || [ -n "$line" ]; do
		case "$line" in
		'['*']')
			section="$line"
			printf '%s\n' "$line"
			;;
		'')
			printf '\n'
			;;
		*)
			if holds_paths "$section"; then
				path_entry "$section" "$line"
			else
				printf '%s\n' "$line"
			fi
			;;
		esac
	done <SpecificExercise.cfg
}

PROJECT_DIR="$(project_folder)"
PROJECT_DIR="${PROJECT_DIR%$'\n'x}"
RULE_SECTIONS=()
RULE_PATHS=()
for BASE in "$TARGET_DIR"/Base*.cfg; do
	if [ -f "$BASE" ]; then
		remember_rules_of "$BASE"
	fi
done
BASE_RULES="${#RULE_PATHS[@]}"
remember_rules_of SpecificExercise.cfg
CONFIGURATION="$(complete_configuration)"
printf '%s\n' "$CONFIGURATION" >"$TARGET_DIR/SpecificExercise.cfg"
