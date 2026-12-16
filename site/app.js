const playerList = document.querySelector("#player-list");
const periodNote = document.querySelector("#period-note");
const periodTabs = [...document.querySelectorAll(".period-tab")];
const toast = document.querySelector("#toast");

const weaponIcons = {
  sword: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m14.7 4.2 5.1-1.3-1.3 5.1-9.2 9.2-3.8-3.8 9.2-9.2ZM5.2 14.8l4 4M3.5 20.5l4.2-4.2"/></svg>',
  axe: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m5 20 9-9M9 16l-2.5-2.5M12.5 12.5 10 10M13 11l-2-2 4.5-4.5a3.5 3.5 0 0 1 5 5L16 14l-2-2"/></svg>',
  bow: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M7 3c7 5 7 13 0 18M4 12h14M14 8l4 4-4 4M4 6l3 6-3 6"/></svg>',
  trident: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 21V5M7 7 12 3l5 4M7 7v4l5-3 5 3V7"/></svg>',
  mace: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m7 3 4 4-4 4-4-4 4-4ZM11 7l9 9M15 15l-2 2M17 17l-2 2M19 19l-2 2"/></svg>',
};

let leaderboard;
let toastTimeout;

async function loadLeaderboard() {
  const response = await fetch("../data-example/leaderboard.json");
  if (!response.ok) {
    throw new Error(`Не удалось загрузить демонстрационные данные (${response.status}).`);
  }
  return response.json();
}

function renderPlayers(periodId) {
  const period = leaderboard.periods[periodId];
  if (!period) {
    throw new Error(`Период «${periodId}» отсутствует в данных.`);
  }

  periodNote.textContent = period.note;
  playerList.setAttribute("aria-labelledby", periodId === "current" ? "tab-current" : "tab-all-time");

  for (const tab of periodTabs) {
    const selected = tab.dataset.period === periodId;
    tab.classList.toggle("is-selected", selected);
    tab.setAttribute("aria-selected", String(selected));
    tab.tabIndex = selected ? 0 : -1;
  }

  playerList.replaceChildren();
  if (period.players.length === 0) {
    const emptyMessage = document.createElement("p");
    emptyMessage.className = "empty-message";
    emptyMessage.textContent = "Для этого периода пока нет игроков.";
    playerList.append(emptyMessage);
    return;
  }

  for (const player of period.players) {
    playerList.append(createPlayerCard(player, leaderboard.weapons));
  }
}

function createPlayerCard(player, weapons) {
  const card = document.createElement("article");
  card.className = `player-card${player.rank === 1 ? " is-top" : ""}`;
  card.style.animationDelay = `${Math.min(player.rank - 1, 8) * 35}ms`;

  const rank = document.createElement("span");
  rank.className = `rank${player.rank === 1 ? " is-gold" : ""}`;
  rank.textContent = `#${player.rank}`;

  const identity = document.createElement("div");
  identity.className = "player-identity";
  const skin = document.createElement("img");
  skin.className = "player-skin";
  skin.src = player.skin;
  skin.alt = `Скин игрока ${player.name}`;
  skin.width = 48;
  skin.height = 48;
  const details = document.createElement("div");
  details.className = "player-details";
  const name = document.createElement("div");
  name.className = "player-name";
  name.textContent = player.name;
  const subtitle = document.createElement("div");
  subtitle.className = "player-subtitle";
  subtitle.textContent = `${player.wins} ПОБЕД`;
  details.append(name, subtitle);
  identity.append(skin, details);

  card.append(rank, identity);
  for (const weapon of weapons) {
    card.append(createWeaponStat(weapon, player.stats[weapon.id]));
  }
  return card;
}

function createWeaponStat(weapon, stat) {
  const item = document.createElement("div");
  item.className = "weapon-stat";

  const label = document.createElement("span");
  label.className = "weapon-mobile-label";
  label.textContent = weapon.shortLabel;

  const level = document.createElement("span");
  level.className = `weapon-level${stat.tier.startsWith("HT") ? " level-high" : ""}`;
  level.textContent = stat.tier;

  const kills = document.createElement("span");
  kills.className = "weapon-kills";
  kills.textContent = `${stat.kills} фр.`;

  item.append(label, level, kills);
  return item;
}

function renderWeaponHeadings(weapons) {
  for (const heading of document.querySelectorAll(".weapon-heading")) {
    const weapon = weapons.find((item) => item.id === heading.dataset.weapon);
    if (!weapon) {
      throw new Error(`Для оружия «${heading.dataset.weapon}» не задана подпись.`);
    }
    heading.innerHTML = `${weaponIcons[weapon.id]} ${weapon.label}`;
  }
}

function showToast(message) {
  toast.textContent = message;
  toast.classList.add("is-visible");
  clearTimeout(toastTimeout);
  toastTimeout = setTimeout(() => toast.classList.remove("is-visible"), 2200);
}

periodTabs.forEach((tab) => {
  tab.addEventListener("click", () => renderPlayers(tab.dataset.period));
});

document.querySelector("#copy-address").addEventListener("click", async () => {
  try {
    await navigator.clipboard.writeText("play.nebula.example");
    showToast("Адрес скопирован");
  } catch (error) {
    showToast("Не удалось скопировать адрес");
    console.error("Не удалось скопировать адрес сервера:", error);
  }
});

loadLeaderboard()
  .then((data) => {
    leaderboard = data;
    renderWeaponHeadings(data.weapons);
    renderPlayers("current");
  })
  .catch((error) => {
    console.error("Ошибка загрузки лидерборда:", error);
    playerList.replaceChildren();
    const message = document.createElement("p");
    message.className = "error-message";
    message.textContent = "Не удалось загрузить игроков. Запустите сайт через локальный веб-сервер.";
    playerList.append(message);
  });
