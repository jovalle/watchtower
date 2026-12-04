// Entries are in story order. Dates are U.S. theatrical releases.
// https://www.hungergamesmovie.com/synopsis/
// https://my.harrypotter.com/fantastic-beasts
// https://www.starwars.com/news/star-wars-movies-and-series-guide
export const sagas = [
  {
    key: "hunger-games",
    name: "The Hunger Games",
    collections: [131635],
    films: [
      [695721, "The Hunger Games: The Ballad of Songbirds & Snakes", "2023-11-17"],
      [1300968, "The Hunger Games: Sunrise on the Reaping", "2026-11-20"],
      [70160, "The Hunger Games", "2012-03-23"],
      [101299, "The Hunger Games: Catching Fire", "2013-11-22"],
      [131631, "The Hunger Games: Mockingjay – Part 1", "2014-11-21"],
      [131634, "The Hunger Games: Mockingjay – Part 2", "2015-11-20"],
    ],
  },
  {
    key: "harry-potter",
    name: "Harry Potter",
    collections: [1241, 435259],
    films: [
      [259316, "Fantastic Beasts and Where to Find Them", "2016-11-18"],
      [338952, "Fantastic Beasts: The Crimes of Grindelwald", "2018-11-16"],
      [338953, "Fantastic Beasts: The Secrets of Dumbledore", "2022-04-15"],
      [671, "Harry Potter and the Sorcerer's Stone", "2001-11-16"],
      [672, "Harry Potter and the Chamber of Secrets", "2002-11-15"],
      [673, "Harry Potter and the Prisoner of Azkaban", "2004-06-04"],
      [674, "Harry Potter and the Goblet of Fire", "2005-11-18"],
      [675, "Harry Potter and the Order of the Phoenix", "2007-07-11"],
      [767, "Harry Potter and the Half-Blood Prince", "2009-07-15"],
      [12444, "Harry Potter and the Deathly Hallows – Part 1", "2010-11-19"],
      [12445, "Harry Potter and the Deathly Hallows – Part 2", "2011-07-15"],
    ],
  },
  {
    key: "star-wars",
    name: "Star Wars",
    collections: [10],
    films: [
      [1893, "Star Wars: Episode I – The Phantom Menace", "1999-05-19"],
      [1894, "Star Wars: Episode II – Attack of the Clones", "2002-05-16"],
      [12180, "Star Wars: The Clone Wars", "2008-08-15"],
      [1895, "Star Wars: Episode III – Revenge of the Sith", "2005-05-19"],
      [348350, "Solo: A Star Wars Story", "2018-05-25"],
      [330459, "Rogue One: A Star Wars Story", "2016-12-16"],
      [11, "Star Wars: A New Hope", "1977-05-25"],
      [1891, "Star Wars: The Empire Strikes Back", "1980-05-21"],
      [1892, "Star Wars: Return of the Jedi", "1983-05-25"],
      [1228710, "Star Wars: The Mandalorian and Grogu", "2026-05-22"],
      [140607, "Star Wars: The Force Awakens", "2015-12-18"],
      [181808, "Star Wars: The Last Jedi", "2017-12-15"],
      [181812, "Star Wars: The Rise of Skywalker", "2019-12-20"],
    ],
  },
] as const;
